package com.devflow.meeting;

import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.user.UserRepository;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reminds people about meeting follow-ups (meeting_followup notifications, under Settings >
 * Notifications, "Meetings and calls"):
 *   - the action items of published minutes that have an owner and a due date and aren't done or
 *     cancelled (an item linked to a task follows the task: done when the task is), unless the minutes
 *     are archived
 *   - the open (unresolved) blockers of Daily Standups that have a follow-up date
 * of meetings that aren't cancelled.
 *
 * "Due tomorrow" goes out the day before the date, from {@link #SEND_AT} in the meeting's time zone, to
 * the owner (a blocker's responsible person, else whoever reported it). "Overdue" goes out from SEND_AT
 * the day after the date (up to {@link #OVERDUE_CATCH_UP_DAYS} days later, if the server was down) to the
 * owner and the meeting's organizer. Each is sent once per date: the follow_up_reminders row is written
 * first, and only the run that writes it sends the notifications, even with several servers. Moving a
 * follow-up to another date brings new reminders for that date. NotificationService checks that each
 * person still sees the project's Meetings and wants these notifications.
 */
@Component
public class FollowUpReminders {

    static final LocalTime SEND_AT = LocalTime.of(9, 0);
    static final int OVERDUE_CATCH_UP_DAYS = 7;
    static final String ACTION_ITEM = "action_item";
    static final String BLOCKER = "blocker";
    static final String DUE_SOON = "due_soon";
    static final String OVERDUE = "overdue";

    private static final Logger log = LoggerFactory.getLogger(FollowUpReminders.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);

    /** One follow-up that may need a reminder. ownerId: who it's for; for blockers, the responsible person or the reporter. */
    record FollowUp(String kind, String itemId, String title, String ownerId, LocalDate dueDate, String meetingId,
            String meetingTitle, String timeZone, String organizerId, String projectId, LocalDate meetingDate) {
    }

    /** A reminder to send now: the follow-up and its stage. */
    record Due(FollowUp followUp, String stage) {
    }

    private static final String ACTION_ITEMS_SQL = """
            select i.id, i.title, i.owner_id, i.due_date, m.id as meeting_id, m.title as meeting_title, m.time_zone,
                   m.created_by, m.project_id, mm.occurrence_date
            from meeting_minutes_action_items i
            join meeting_minutes mm on mm.id = i.minutes_id
            join meetings m on m.id = mm.meeting_id
            left join tasks t on t.id = i.task_id
            where i.owner_id is not null and i.due_date between ? and ?
              and mm.status <> 'archived' and mm.revision > 0 and m.cancelled_at is null
              and (case when t.id is not null then t.status <> 'done' else i.status in ('open', 'in_progress') end)""";

    private static final String BLOCKERS_SQL = """
            select b.id, b.description, coalesce(b.responsible_id, b.reported_by) as owner_id, b.follow_up_date,
                   m.id as meeting_id, m.title as meeting_title, m.time_zone, m.created_by, m.project_id,
                   b.occurrence_date
            from standup_blockers b
            join meetings m on m.id = b.meeting_id
            where b.resolved_at is null and b.follow_up_date between ? and ? and m.cancelled_at is null""";

    private final NotificationService notifications;
    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final TimeSource time;
    private final TransactionTemplate transactions;
    /** devflow.meetings.follow-up-reminders: false stops the job (the integration tests call sendDue themselves). */
    private final boolean enabled;

    public FollowUpReminders(NotificationService notifications, UserRepository users, JdbcTemplate jdbc, TimeSource time,
            PlatformTransactionManager transactionManager,
            @Value("${devflow.meetings.follow-up-reminders:true}") boolean enabled) {
        this.notifications = notifications;
        this.users = users;
        this.jdbc = jdbc;
        this.time = time;
        this.transactions = new TransactionTemplate(transactionManager);
        this.enabled = enabled;
    }

    @Scheduled(fixedDelay = 15, initialDelay = 1, timeUnit = TimeUnit.MINUTES)
    void run() {
        if (!enabled) {
            return;
        }
        try {
            sendDue(time.now());
        } catch (RuntimeException ex) {
            log.warn("Follow-up reminders failed; trying again in 15 minutes", ex);
        }
    }

    /** Sends the reminders due at {@code now}. Returns how many notifications went out. */
    public int sendDue(Instant now) {
        List<Due> due = transactions.execute(status -> findDue(now));
        int sent = 0;
        for (Due reminder : due == null ? List.<Due>of() : due) {
            Integer count = transactions.execute(status -> remind(reminder, now));
            sent += count == null ? 0 : count;
        }
        return sent;
    }

    /**
     * The follow-ups whose reminder is due at {@code now}, in their meeting's time zone. Candidates are
     * read with a margin of a day either side of the UTC date (every time zone is within 14 hours of it).
     */
    private List<Due> findDue(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate from = today.minusDays(OVERDUE_CATCH_UP_DAYS + 1L);
        LocalDate to = today.plusDays(2);
        List<FollowUp> candidates = new ArrayList<>();
        candidates.addAll(jdbc.query(ACTION_ITEMS_SQL, (rs, n) -> new FollowUp(ACTION_ITEM, rs.getString("id"),
                rs.getString("title"), rs.getString("owner_id"), rs.getObject("due_date", LocalDate.class),
                rs.getString("meeting_id"), rs.getString("meeting_title"), rs.getString("time_zone"),
                rs.getString("created_by"), rs.getString("project_id"), rs.getObject("occurrence_date", LocalDate.class)),
                from, to));
        candidates.addAll(jdbc.query(BLOCKERS_SQL, (rs, n) -> new FollowUp(BLOCKER, rs.getString("id"),
                rs.getString("description"), rs.getString("owner_id"), rs.getObject("follow_up_date", LocalDate.class),
                rs.getString("meeting_id"), rs.getString("meeting_title"), rs.getString("time_zone"),
                rs.getString("created_by"), rs.getString("project_id"), rs.getObject("occurrence_date", LocalDate.class)),
                from, to));
        List<Due> due = new ArrayList<>();
        for (FollowUp followUp : candidates) {
            String stage = stage(followUp.dueDate(), ZonedDateTime.ofInstant(now, zone(followUp.timeZone())));
            if (stage != null) {
                due.add(new Due(followUp, stage));
            }
        }
        return due;
    }

    /**
     * The reminder due at this local time for a follow-up due on {@code dueDate}, or null: due_soon on the
     * day before from SEND_AT; overdue from SEND_AT the day after, until OVERDUE_CATCH_UP_DAYS days after.
     */
    static String stage(LocalDate dueDate, ZonedDateTime local) {
        LocalDate today = local.toLocalDate();
        boolean afterSendTime = !local.toLocalTime().isBefore(SEND_AT);
        if (today.equals(dueDate.minusDays(1))) {
            return afterSendTime ? DUE_SOON : null;
        }
        if (today.isAfter(dueDate) && !today.isAfter(dueDate.plusDays(OVERDUE_CATCH_UP_DAYS))) {
            return today.equals(dueDate.plusDays(1)) && !afterSendTime ? null : OVERDUE;
        }
        return null;
    }

    private static ZoneId zone(String timeZone) {
        try {
            return ZoneId.of(timeZone);
        } catch (DateTimeException | NullPointerException e) {
            return ZoneOffset.UTC;
        }
    }

    /** In its own transaction: claims the reminder, then notifies the owner (and the organizer, when overdue). */
    private int remind(Due due, Instant now) {
        FollowUp item = due.followUp();
        int claimed = jdbc.update("insert ignore into follow_up_reminders (kind, item_id, stage, due_date, sent_at)"
                + " values (?, ?, ?, ?, ?)", item.kind(), item.itemId(), due.stage(), item.dueDate(),
                LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        if (claimed == 0) {
            return 0; // another run (or server) sent it
        }
        boolean overdue = OVERDUE.equals(due.stage());
        String what = ACTION_ITEM.equals(item.kind()) ? "Action item" : "Blocker follow-up";
        // Shown as "<message>: <target>" (NotificationMenu.vue), the excerpt below it.
        String message = what + (overdue ? " overdue since " + DAY.format(item.dueDate()) : " due tomorrow");
        // notifications.target holds 60 characters, message 100.
        String target = Text.truncate(Text.trim(item.title()).replace('\n', ' '), 60);
        String from = "From " + item.meetingTitle() + " (" + DAY.format(item.meetingDate()) + ")";
        NotificationSubject subject = ACTION_ITEM.equals(item.kind())
                ? NotificationSubject.minutes(item.meetingId(), item.meetingDate())
                : NotificationSubject.meeting(item.meetingId());

        int sent = 0;
        if (notifications.notifyFromSystem(item.ownerId(), "meeting_followup", item.projectId(), item.organizerId(),
                message, target, Text.truncate(from, 255), subject)) {
            sent++;
        }
        // Overdue: the organizer too, unless it's their own follow-up.
        if (overdue && item.organizerId() != null && !item.organizerId().equals(item.ownerId())) {
            String owner = users.findById(item.ownerId()).map(user -> user.getName()).orElse("A former member");
            if (notifications.notifyFromSystem(item.organizerId(), "meeting_followup", item.projectId(),
                    item.organizerId(), message, target, Text.truncate("For " + owner + " · " + from, 255), subject)) {
                sent++;
            }
        }
        return sent;
    }
}
