package com.devflow.meeting;

import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.project.Project;
import com.devflow.project.ProjectRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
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
 * Reminds the people invited to a meeting {@link #LEAD} before each occurrence: a notification
 * (meeting_reminder, which arrives live as a toast with Join on open pages), for whoever still sees
 * the project's Meetings and wants meeting notifications.
 *
 * Every minute it looks for occurrences starting within the next 10 minutes. Each reminder is sent
 * once: the meeting_reminders row (meeting + occurrence) is written first, and only the run that
 * writes it sends the notifications, even with several servers. Occurrences that have already
 * started aren't reminded about (after the server was down, say): a late reminder is no use.
 */
@Component
public class MeetingReminders {

    static final Duration LEAD = Duration.ofMinutes(10);

    private static final Logger log = LoggerFactory.getLogger(MeetingReminders.class);

    /** One occurrence to remind about. */
    record Due(String meetingId, Instant occurrence) {
    }

    private final MeetingRepository meetings;
    private final ProjectRepository projects;
    private final NotificationService notifications;
    private final JdbcTemplate jdbc;
    private final TimeSource time;
    private final TransactionTemplate transactions;
    /** devflow.meetings.reminders: false stops the job (the integration tests call sendDue themselves). */
    private final boolean enabled;

    public MeetingReminders(MeetingRepository meetings, ProjectRepository projects, NotificationService notifications,
            JdbcTemplate jdbc, TimeSource time, PlatformTransactionManager transactionManager,
            @Value("${devflow.meetings.reminders:true}") boolean enabled) {
        this.enabled = enabled;
        this.meetings = meetings;
        this.projects = projects;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.time = time;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelay = 60, initialDelay = 30, timeUnit = TimeUnit.SECONDS)
    void run() {
        if (!enabled) {
            return;
        }
        try {
            sendDue(time.now());
        } catch (RuntimeException ex) {
            log.warn("Meeting reminders failed; trying again in a minute", ex);
        }
    }

    /** Sends the reminders due at {@code now}: occurrences starting in (now, now + 10 minutes]. Returns how many were sent. */
    public int sendDue(Instant now) {
        Instant until = now.plus(LEAD);
        List<Due> due = transactions.execute(status -> {
            List<Due> found = new ArrayList<>();
            for (Meeting meeting : meetings.findDueForReminders(now, until)) {
                MeetingOccurrences.between(meeting.getStartsAt(), meeting.zone(), meeting.repeatRule(), 0, now,
                        until.plusMillis(1)).forEach(start -> found.add(new Due(meeting.getId(), start)));
            }
            return found;
        });
        int sent = 0;
        for (Due reminder : due == null ? List.<Due>of() : due) {
            Integer count = transactions.execute(status -> remind(reminder, now));
            sent += count == null ? 0 : count;
        }
        return sent;
    }

    /** In its own transaction: claims the reminder, then notifies everyone invited. */
    private int remind(Due due, Instant now) {
        Meeting meeting = meetings.findById(due.meetingId()).orElse(null);
        if (meeting == null || meeting.isCancelled()) {
            return 0;
        }
        int claimed = jdbc.update("insert ignore into meeting_reminders (meeting_id, occurrence_at, sent_at) values (?, ?, ?)",
                meeting.getId(), LocalDateTime.ofInstant(due.occurrence(), ZoneOffset.UTC),
                LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        if (claimed == 0) {
            return 0; // another run (or server) sent it
        }
        Project project = projects.findById(meeting.getProjectId()).orElse(null);
        if (project == null) {
            return 0;
        }
        long minutes = Math.max(1, (Duration.between(now, due.occurrence()).toSeconds() + 59) / 60);
        // Shown as "<title> starts in 10 minutes" (src/utils/notifications.js).
        String message = "starts in " + minutes + (minutes == 1 ? " minute" : " minutes");
        String excerpt = MeetingService.schedule(meeting);
        int sent = 0;
        for (String userId : meeting.invitedIds(project.getMemberIds())) {
            if (notifications.notifyFromSystem(userId, "meeting_reminder", project.getId(), meeting.getCreatedBy(),
                    message, Text.truncate(meeting.getTitle(), 60), Text.truncate(excerpt, 255),
                    NotificationSubject.meeting(meeting.getId()))) {
                sent++;
            }
        }
        return sent;
    }
}
