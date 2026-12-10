package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.ProjectPermission;
import com.devflow.chat.ChatService;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.ForbiddenException;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.decision.DecisionService;
import com.devflow.live.LiveUpdates;
import com.devflow.meeting.MeetingAttachmentResponses.Attachment;
import com.devflow.meeting.MeetingWorkflows.Context;
import com.devflow.meeting.MinutesContent.ActionItem;
import com.devflow.meeting.MinutesContent.AgendaEntry;
import com.devflow.meeting.MinutesResponses.DateEntry;
import com.devflow.meeting.MinutesResponses.Detail;
import com.devflow.meeting.MinutesResponses.Export;
import com.devflow.meeting.MinutesResponses.ItemProgress;
import com.devflow.meeting.MinutesResponses.Overview;
import com.devflow.meeting.MinutesResponses.Permissions;
import com.devflow.meeting.MinutesResponses.RevisionInfo;
import com.devflow.meeting.MinutesResponses.RevisionView;
import com.devflow.meeting.MinutesResponses.Summary;
import com.devflow.meeting.MinutesResponses.TaskRef;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import com.devflow.task.Task;
import com.devflow.task.TaskMeta;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minutes of Meeting: one set of minutes per date a meeting met, written in DevFlow (this service) or
 * uploaded as a document (MeetingAttachmentService, category "minutes").
 *
 *   GET    /api/meetings/{meetingId}/minutes                 the dates, their minutes and documents
 *   GET    /api/meetings/{meetingId}/minutes/{date}          one date's minutes (404: none yet)
 *   GET    /api/meetings/{meetingId}/minutes/{date}/template new minutes, filled in from the meeting
 *   POST   /api/meetings/{meetingId}/minutes/{date}          start them (a draft) { content }
 *   PUT    /api/meeting-minutes/{id}/draft                   save the draft (If-Match) { content }
 *   POST   /api/meeting-minutes/{id}/publish                 publish the draft as the next revision (If-Match)
 *   POST   /api/meeting-minutes/{id}/revise                  start a revision of the published version (If-Match)
 *   DELETE /api/meeting-minutes/{id}/draft                   discard the revision, or delete never-published minutes
 *   POST   /api/meeting-minutes/{id}/archive                 archive them: read-only from then on (If-Match)
 *   GET    /api/meeting-minutes/{id}/revisions/{revision}    a published version, as it was
 *   PATCH  /api/meeting-minutes/{id}/action-items/{itemId}   a published action item's status { status }
 *   GET    /api/meeting-minutes/{id}/export?format=pdf|docx  the latest revision (&revision=n, or &draft=true)
 *
 * Statuses: draft (never published) → published (revision 1) → revised (2, 3...) → archived. Publishing
 * keeps each revision as it was (meeting_minutes_revisions): a published version is never overwritten;
 * changing it means starting a revision (a draft beside it) and publishing that.
 *
 * Who may do what (every check is made here; the frontend only hides what these refuse):
 *   read published, export them     whoever sees the meeting (meetings.view)
 *   write (start, edit drafts)      meetings.manage, or meetings.participate and the organizer or invited
 *   manage (publish, archive)       meetings.manage, or meetings.participate and the organizer
 *   delete never-published minutes  managers, or whoever started them
 *   update an action item's status  writers, or its owner (with meetings.participate)
 * A cancelled meeting's minutes can be read but not changed (409).
 *
 * Publishing (and only publishing: never saving a draft) notifies, never the signed-in user: the people
 * invited and who attended ("meeting_minutes": "published the minutes of", "revised the minutes of"),
 * except owners of newly assigned action items, who get one "meeting_action" naming their items instead;
 * DevFlow Bot posts a link in the project's group. Every change goes out live ("meeting.minutes").
 */
@Service
public class MeetingMinutesService {

    private static final int ACTIVITY_TARGET_MAX = 60;
    private static final int DATES_SHOWN = 30;
    private static final int DAYS_BACK = 180;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);

    private static final String ROW_SQL = "select id, meeting_id, occurrence_date, status, revision, draft, created_by,"
            + " created_at, updated_by, updated_at, published_by, published_at, archived_by, archived_at, version"
            + " from meeting_minutes";

    private final MeetingWorkflows workflows;
    private final MeetingAttachmentService attachments;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final LiveUpdates live;
    private final ChatService chat;
    private final CurrentUser currentUser;
    private final UserRepository users;
    private final TimeSource time;
    private final DecisionService decisions;

    public MeetingMinutesService(MeetingWorkflows workflows, MeetingAttachmentService attachments, JdbcTemplate jdbc,
            JsonMapper json, ActivityService activity, NotificationService notifications, LiveUpdates live,
            ChatService chat, CurrentUser currentUser, UserRepository users, TimeSource time,
            DecisionService decisions) {
        this.workflows = workflows;
        this.attachments = attachments;
        this.jdbc = jdbc;
        this.json = json;
        this.activity = activity;
        this.notifications = notifications;
        this.live = live;
        this.chat = chat;
        this.currentUser = currentUser;
        this.users = users;
        this.time = time;
        this.decisions = decisions;
    }

    /** A row of meeting_minutes. draft: the working copy's JSON, or null. */
    record Row(String id, String meetingId, LocalDate date, String status, int revision, String draft,
            String createdBy, Instant createdAt, String updatedBy, Instant updatedAt, String publishedBy,
            Instant publishedAt, String archivedBy, Instant archivedAt, long version) {

        boolean isArchived() {
            return "archived".equals(status);
        }

        boolean isPublished() {
            return revision > 0;
        }
    }

    // ---------- Reading ----------

    @Transactional(readOnly = true)
    public Overview overview(String meetingId) {
        Context context = workflows.read(meetingId, null);
        boolean canWrite = canWrite(context);
        Map<LocalDate, Row> rows = new HashMap<>();
        for (Row row : jdbc.query(ROW_SQL + " where meeting_id = ?", this::row, meetingId)) {
            if (row.isPublished() || canWrite) {
                rows.put(row.date(), canWrite ? row : publishedOnly(row));
            }
        }
        Map<LocalDate, List<Attachment>> files = attachments.minutesFiles(context).stream()
                .collect(Collectors.groupingBy(Attachment::occurrenceDate, TreeMap::new, Collectors.toList()));
        Set<LocalDate> dates = new java.util.TreeSet<>(Comparator.reverseOrder());
        dates.addAll(meetingDates(context.meeting()));
        dates.addAll(rows.keySet());
        dates.addAll(files.keySet());
        List<DateEntry> entries = dates.stream()
                .map(date -> new DateEntry(date, summary(rows.get(date)), files.getOrDefault(date, List.of())))
                .toList();
        return new Overview(meetingId, canWrite, canManage(context), entries);
    }

    @Transactional(readOnly = true)
    public Detail detail(String meetingId, LocalDate date) {
        Context context = workflows.read(meetingId, null);
        Row row = findByDate(meetingId, date, false);
        if (row == null || (!row.isPublished() && !canWrite(context))) {
            throw new NotFoundException("There are no minutes for this date yet.");
        }
        return detail(context, row);
    }

    /** New minutes for this date, filled in from the meeting: title, times, organizer, attendees, agenda. */
    @Transactional(readOnly = true)
    public MinutesContent template(String meetingId, LocalDate date) {
        Context context = workflows.read(meetingId, null);
        requireWrite(context);
        requireMeetingDate(context.meeting(), date);
        return template(context, date);
    }

    @Transactional(readOnly = true)
    public RevisionView revision(String minutesId, int revision) {
        Row row = find(minutesId, false);
        Context context = workflows.read(row.meetingId(), null);
        if (revision < 1 || revision > row.revision()) {
            throw new NotFoundException("This revision doesn’t exist.");
        }
        return revisionView(row.id(), revision, context);
    }

    // ---------- Writing ----------

    @Transactional
    public Detail create(String meetingId, LocalDate date, MinutesContent content) {
        requireWrite(workflows.read(meetingId, null));
        Context context = workflows.change(meetingId, null);
        requireWrite(context);
        requireMeetingDate(context.meeting(), date);
        if (findByDate(meetingId, date, true) != null) {
            throw new ConflictException("This date already has minutes. Open them to edit.");
        }
        MinutesContent clean = normalize(content, context, date, List.of());
        String id = Ids.newId("mm");
        LocalDateTime now = MeetingWorkflows.utc(time.now());
        jdbc.update("insert into meeting_minutes (id, meeting_id, occurrence_date, status, revision, draft, created_by,"
                + " created_at, updated_by, updated_at) values (?, ?, ?, 'draft', 0, ?, ?, ?, ?, ?)", id, meetingId, date,
                json.writeValueAsString(clean), workflows.me(), now, workflows.me(), now);
        changed(context);
        return detail(context, find(id, false));
    }

    @Transactional
    public Detail saveDraft(String minutesId, MinutesContent content, Long expectedVersion) {
        Locked locked = lockForWrite(minutesId, expectedVersion);
        if (locked.row().draft() == null) {
            throw new ConflictException("These minutes are published. Start a revision to change them.");
        }
        MinutesContent clean = normalize(content, locked.context(), locked.row().date(), bases(locked.row()));
        jdbc.update("update meeting_minutes set draft = ?, updated_by = ?, updated_at = ?, version = version + 1"
                + " where id = ?", json.writeValueAsString(clean), workflows.me(), MeetingWorkflows.utc(time.now()),
                minutesId);
        changed(locked.context());
        return detail(locked.context(), find(minutesId, false));
    }

    @Transactional
    public Detail publish(String minutesId, Long expectedVersion) {
        Locked locked = lockForManage(minutesId, expectedVersion);
        Row row = locked.row();
        Context context = locked.context();
        if (row.draft() == null) {
            throw new ConflictException("There’s nothing new to publish: start a revision first.");
        }
        // Checked again: a linked task may have moved or gone since the draft was saved. Items that were
        // published before keep their progress now (their status changes without revisions).
        MinutesContent content = withProgress(row.id(), normalize(parse(row.draft()), context, row.date(), bases(row)),
                true);
        int revision = row.revision() + 1;
        Instant now = time.now();
        LocalDateTime utcNow = MeetingWorkflows.utc(now);
        Map<String, String> ownersBefore = jdbc.query("select id, owner_id from meeting_minutes_action_items"
                + " where minutes_id = ?", (rs, n) -> new String[] {rs.getString(1), rs.getString(2)}, row.id()).stream()
                .collect(HashMap::new, (map, pair) -> map.put(pair[0], pair[1]), HashMap::putAll);

        jdbc.update("insert into meeting_minutes_revisions (minutes_id, revision, content, published_by, published_at)"
                + " values (?, ?, ?, ?, ?)", row.id(), revision, json.writeValueAsString(content), workflows.me(), utcNow);
        jdbc.update("update meeting_minutes set status = ?, revision = ?, draft = null, updated_by = ?, updated_at = ?,"
                + " published_by = ?, published_at = ?, version = version + 1 where id = ?",
                revision == 1 ? "published" : "revised", revision, workflows.me(), utcNow, workflows.me(), utcNow, row.id());
        syncItems(row.id(), content.actionItems(), utcNow);
        // The decisions go into the project's Decision Log (removed ones are withdrawn there).
        decisions.syncFromMinutes(context.project(), context.meeting().getId(), context.meeting().getTitle(), row.id(),
                row.date(), revision, content.decisions(), content.attendeeIds());

        String title = context.meeting().getTitle();
        String what = revision == 1 ? "published the minutes of" : "revised the minutes of";
        String day = DAY.format(row.date());
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(), what, Text.truncate(title, ACTIVITY_TARGET_MAX), day);

        // Owners of newly assigned items get one notification naming them (instead of the general one).
        Map<String, List<ActionItem>> assigned = new LinkedHashMap<>();
        for (ActionItem item : content.actionItems()) {
            if (item.ownerId() != null && !item.ownerId().equals(ownersBefore.get(item.id()))) {
                assigned.computeIfAbsent(item.ownerId(), owner -> new ArrayList<>()).add(item);
            }
        }
        Set<String> told = new LinkedHashSet<>(workflows.participantIds(context));
        told.addAll(content.attendeeIds());
        told.add(context.meeting().getCreatedBy());
        told.removeAll(assigned.keySet());
        for (String userId : told) {
            notifications.notify(userId, "meeting_minutes", context.project().getId(), what, Text.truncate(title, 60),
                    day, NotificationSubject.meeting(context.meeting().getId()));
        }
        assigned.forEach((ownerId, items) -> notifications.notify(ownerId, "meeting_action", context.project().getId(),
                items.size() == 1 ? "assigned you an action item in" : "assigned you " + items.size() + " action items in",
                Text.truncate(title, 60),
                Text.truncate(items.stream().map(ActionItem::title).collect(Collectors.joining(", ")), 255),
                NotificationSubject.meeting(context.meeting().getId())));
        chat.postToProjectGroup(context.project().getId(), currentUser.user().getName() + " " + what + " “" + title
                + "” (" + day + ").", minutesLink(context, row.date()));
        changed(context);
        return detail(context, find(row.id(), false));
    }

    /** Starts a revision: a working copy of the published version (with its items' progress now). */
    @Transactional
    public Detail revise(String minutesId, Long expectedVersion) {
        Locked locked = lockForWrite(minutesId, expectedVersion);
        Row row = locked.row();
        if (!row.isPublished()) {
            throw new ConflictException("These minutes haven’t been published yet: edit the draft.");
        }
        if (row.draft() != null) {
            throw new ConflictException("A revision is already in progress.");
        }
        MinutesContent published = withProgress(row.id(), parse(revisionJson(row.id(), row.revision())), true);
        jdbc.update("update meeting_minutes set draft = ?, updated_by = ?, updated_at = ?, version = version + 1"
                + " where id = ?", json.writeValueAsString(published), workflows.me(), MeetingWorkflows.utc(time.now()),
                row.id());
        changed(locked.context());
        return detail(locked.context(), find(row.id(), false));
    }

    /** Discards the revision in progress, or deletes minutes that were never published (204). */
    @Transactional
    public void discard(String minutesId, Long expectedVersion) {
        Locked locked = lockForWrite(minutesId, expectedVersion);
        Row row = locked.row();
        Context context = locked.context();
        if (!row.isPublished()) {
            if (!canManage(context) && !row.createdBy().equals(workflows.me())) {
                throw new ForbiddenException("Only whoever started these minutes, the organizer, or someone who"
                        + " schedules meetings can delete them.");
            }
            jdbc.update("delete from meeting_minutes where id = ?", row.id());
            activity.recordForMeeting(context.project().getId(), context.meeting().getId(), "deleted draft minutes of",
                    Text.truncate(context.meeting().getTitle(), ACTIVITY_TARGET_MAX), DAY.format(row.date()));
        } else {
            if (row.draft() == null) {
                throw new ConflictException("There’s no revision in progress to discard.");
            }
            jdbc.update("update meeting_minutes set draft = null, updated_by = ?, updated_at = ?, version = version + 1"
                    + " where id = ?", workflows.me(), MeetingWorkflows.utc(time.now()), row.id());
        }
        changed(context);
    }

    /** Archives published minutes: read-only from then on, and still there for whoever sees the meeting. */
    @Transactional
    public Detail archive(String minutesId, Long expectedVersion) {
        Locked locked = lockForManage(minutesId, expectedVersion);
        Row row = locked.row();
        if (!row.isPublished()) {
            throw new ConflictException("Only published minutes can be archived. Delete the draft instead.");
        }
        if (row.draft() != null) {
            throw new ConflictException("A revision is in progress: publish or discard it before archiving.");
        }
        LocalDateTime now = MeetingWorkflows.utc(time.now());
        jdbc.update("update meeting_minutes set status = 'archived', draft = null, archived_by = ?, archived_at = ?,"
                + " updated_by = ?, updated_at = ?, version = version + 1 where id = ?", workflows.me(), now,
                workflows.me(), now, row.id());
        activity.recordForMeeting(locked.context().project().getId(), locked.context().meeting().getId(), "archived the minutes of",
                Text.truncate(locked.context().meeting().getTitle(), ACTIVITY_TARGET_MAX), DAY.format(row.date()));
        changed(locked.context());
        return detail(locked.context(), find(row.id(), false));
    }

    /**
     * A published action item's status, without a new revision: its owner or someone who writes the
     * minutes. One that follows a linked task shows the task's status instead (409 here).
     */
    @Transactional
    public Detail updateItem(String minutesId, String itemId, String status) {
        Row peek = find(minutesId, false);
        workflows.read(peek.meetingId(), null);
        Context context = workflows.change(peek.meetingId(), null);
        Row row = find(minutesId, true);
        if (row.isArchived()) {
            throw new ConflictException("These minutes are archived, so they can’t be changed.");
        }
        List<Map<String, Object>> found = jdbc.queryForList("select owner_id, task_id, title from"
                + " meeting_minutes_action_items where id = ? and minutes_id = ? for update", itemId, row.id());
        if (found.isEmpty()) {
            throw new NotFoundException("This action item isn’t in the published minutes.");
        }
        String owner = (String) found.get(0).get("owner_id");
        if (!canUpdateItem(context, owner)) {
            throw new ForbiddenException("Only the item's owner or someone who writes these minutes can update it.");
        }
        if (found.get(0).get("task_id") != null) {
            throw new ConflictException("This item follows its linked task: change the task's status instead.");
        }
        String clean = Objects.requireNonNullElse(status, "").trim();
        if (!MinutesRules.ITEM_STATUSES.contains(clean)) {
            throw ValidationException.of("status", "Choose open, in progress, done or cancelled.");
        }
        jdbc.update("update meeting_minutes_action_items set status = ?, status_updated_by = ?, status_updated_at = ?"
                + " where id = ?", clean, workflows.me(), MeetingWorkflows.utc(time.now()), itemId);
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(), "updated an action item in",
                Text.truncate(context.meeting().getTitle(), ACTIVITY_TARGET_MAX),
                Text.truncate(found.get(0).get("title") + ": " + clean.replace('_', ' '), 255));
        changed(context);
        return detail(context, find(row.id(), false));
    }

    /**
     * Uploads minutes documents for a date the meeting met (PDF, .docx or text; organizers and meetings
     * managers): the people invited are told, and DevFlow Bot posts a link, as when minutes are published.
     */
    @Transactional
    public Overview uploadDocument(String meetingId, LocalDate date, List<org.springframework.web.multipart.MultipartFile> files) {
        Context seen = workflows.read(meetingId, null);
        requireManage(seen);
        requireMeetingDate(seen.meeting(), date);
        List<String> names = attachments.uploadMinutes(meetingId, date, files, context -> {
            requireManage(context);
            Row row = findByDate(meetingId, date, true);
            if (row != null && row.isArchived()) {
                throw new ConflictException("These minutes are archived, so no documents can be added.");
            }
        });
        Context context = workflows.read(meetingId, null);
        String title = context.meeting().getTitle();
        String day = DAY.format(date);
        Set<String> told = new LinkedHashSet<>(workflows.participantIds(context));
        told.add(context.meeting().getCreatedBy());
        for (String userId : told) {
            notifications.notify(userId, "meeting_minutes", context.project().getId(), "uploaded the minutes of",
                    Text.truncate(title, 60), Text.truncate(day + ": " + String.join(", ", names), 255),
                    NotificationSubject.meeting(context.meeting().getId()));
        }
        chat.postToProjectGroup(context.project().getId(), currentUser.user().getName() + " uploaded the minutes of “"
                + title + "” (" + day + ").", minutesLink(context, date));
        return overview(meetingId);
    }

    // ---------- Export ----------

    /**
     * The minutes as a PDF or Word document: the latest published revision, an earlier one
     * (revision), or the draft (draft, for people who may edit it; marked as a draft).
     */
    @Transactional(readOnly = true)
    public MinutesResponses.ExportSource export(String minutesId, String format, Integer revision, boolean draft) {
        Row row = find(minutesId, false);
        Context context = workflows.read(row.meetingId(), null);
        String kind = Objects.requireNonNullElse(format, "pdf").toLowerCase(Locale.ROOT);
        if (!kind.equals("pdf") && !kind.equals("docx")) {
            throw ValidationException.of("format", "Export as pdf or docx.");
        }
        MinutesContent content;
        String label;
        if (draft) {
            if (!canWrite(context) || row.draft() == null) {
                throw new NotFoundException("There’s no draft to export.");
            }
            content = parse(row.draft());
            label = "Draft";
        } else {
            int wanted = revision == null ? row.revision() : revision;
            if (wanted < 1 || wanted > row.revision()) {
                throw new NotFoundException("These minutes haven’t been published yet.");
            }
            RevisionView view = revisionView(row.id(), wanted, context);
            content = view.content();
            label = "Revision " + wanted + " · published " + DAY.format(LocalDate.ofInstant(view.publishedAt(),
                    context.meeting().zone())) + " by " + name(view.publishedBy());
            if (wanted == row.revision()) {
                content = withProgress(row.id(), content, false);
            }
        }
        MinutesDocument document = document(context, content, label, draft, row.isArchived() && !draft);
        return new MinutesResponses.ExportSource(document, fileName(context.meeting().getTitle()) + " minutes "
                + row.date(), kind);
    }

    /** The file itself, made outside any transaction (a large PDF takes a moment). */
    public static Export render(MinutesResponses.ExportSource source) {
        return source.format().equals("pdf")
                ? new Export(source.baseName() + ".pdf", "application/pdf", MinutesPdf.write(source.document()))
                : new Export(source.baseName() + ".docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        MinutesDocx.write(source.document()));
    }

    // ---------- Helpers ----------

    private record Locked(Context context, Row row) {
    }

    /** The minutes for a change by a writer: access first, then the meeting and the minutes locked. */
    private Locked lockForWrite(String minutesId, Long expectedVersion) {
        Row peek = find(minutesId, false);
        requireWrite(workflows.read(peek.meetingId(), null));
        Context context = workflows.change(peek.meetingId(), null);
        requireWrite(context);
        return new Locked(context, lockedRow(minutesId, expectedVersion, context));
    }

    private Locked lockForManage(String minutesId, Long expectedVersion) {
        Row peek = find(minutesId, false);
        requireManage(workflows.read(peek.meetingId(), null));
        Context context = workflows.change(peek.meetingId(), null);
        requireManage(context);
        return new Locked(context, lockedRow(minutesId, expectedVersion, context));
    }

    private Row lockedRow(String minutesId, Long expectedVersion, Context context) {
        Row row = find(minutesId, true);
        if (row.isArchived()) {
            throw new ConflictException("These minutes are archived, so they can’t be changed.");
        }
        if (expectedVersion == null) {
            throw ValidationException.of("If-Match", "Send the version of the minutes you loaded (If-Match).");
        }
        if (expectedVersion != row.version()) {
            throw ConflictException.outdated("Someone else changed these minutes meanwhile. Load the latest version.",
                    detail(context, row));
        }
        return row;
    }

    boolean canWrite(Context context) {
        if (workflows.has(context.project(), ProjectPermission.MANAGE_MEETINGS)) {
            return true;
        }
        return workflows.has(context.project(), ProjectPermission.PARTICIPATE_MEETINGS)
                && (workflows.isOrganizer(context.meeting()) || workflows.isParticipant(context));
    }

    boolean canManage(Context context) {
        return workflows.organizesOrManages(context);
    }

    private boolean canUpdateItem(Context context, String ownerId) {
        return canWrite(context) || (workflows.me().equals(ownerId)
                && workflows.has(context.project(), ProjectPermission.PARTICIPATE_MEETINGS));
    }

    private void requireWrite(Context context) {
        if (!canWrite(context)) {
            workflows.require(context.project(), ProjectPermission.PARTICIPATE_MEETINGS,
                    MeetingWorkflows.PARTICIPATE_MESSAGE);
            throw new ForbiddenException("Only the organizer, the people invited, or someone who schedules meetings"
                    + " can write the minutes of “" + context.meeting().getTitle() + "”.");
        }
    }

    private void requireManage(Context context) {
        if (!canManage(context)) {
            workflows.require(context.project(), ProjectPermission.PARTICIPATE_MEETINGS,
                    MeetingWorkflows.PARTICIPATE_MESSAGE);
            throw new ForbiddenException("Only the organizer or someone who schedules meetings can publish or archive"
                    + " the minutes of “" + context.meeting().getTitle() + "”.");
        }
    }

    /** 400 unless the meeting met (or next meets) on this date, in its own time zone. */
    private void requireMeetingDate(Meeting meeting, LocalDate date) {
        if (!meetingDates(meeting).contains(date)) {
            throw ValidationException.of("date", "“" + meeting.getTitle() + "” doesn’t meet on " + DAY.format(date)
                    + ". Choose one of the dates it met.");
        }
    }

    /**
     * The dates the meeting met in the last 180 days (the latest 30) and the next date it meets, in its
     * own time zone, newest first; a cancelled meeting's stop at the day it was cancelled.
     */
    List<LocalDate> meetingDates(Meeting meeting) {
        ZoneId zone = meeting.zone();
        Instant now = time.now();
        Instant end = now;
        if (meeting.isCancelled()) {
            end = meeting.getCancelledAt().isBefore(now) ? meeting.getCancelledAt() : now;
        } else {
            end = MeetingOccurrences.next(meeting.getStartsAt(), zone, meeting.repeatRule(), now).map(next -> next
                    .plusSeconds(1)).orElse(now);
        }
        Instant from = now.minus(java.time.Duration.ofDays(DAYS_BACK));
        List<Instant> starts = MeetingOccurrences.between(meeting.getStartsAt(), zone, meeting.repeatRule(), 0, from,
                end.isAfter(from) ? end : from.plusSeconds(1));
        Set<LocalDate> dates = new LinkedHashSet<>();
        for (int i = starts.size() - 1; i >= 0 && dates.size() < DATES_SHOWN; i--) {
            dates.add(LocalDate.ofInstant(starts.get(i), zone));
        }
        return List.copyOf(dates);
    }

    private MinutesContent template(Context context, LocalDate date) {
        Meeting meeting = context.meeting();
        ZoneId zone = meeting.zone();
        java.time.LocalTime start = LocalDateTime.ofInstant(meeting.getStartsAt(), zone).toLocalTime();
        java.time.LocalTime end = start.plusMinutes(meeting.getDurationMinutes());
        List<AgendaEntry> agenda = meeting.getAgendaItems().stream()
                .map(item -> new AgendaEntry(item.title(), item.description())).toList();
        if (agenda.isEmpty() && !Text.trim(meeting.getAgenda()).isEmpty()) {
            agenda = List.of(new AgendaEntry("Agenda", Text.truncate(meeting.getAgenda(), MinutesRules.AGENDA_NOTES_MAX)));
        }
        Instant after = date.plusDays(1).atStartOfDay(zone).toInstant();
        LocalDate next = meeting.isCancelled() ? null : MeetingOccurrences.next(meeting.getStartsAt(), zone,
                meeting.repeatRule(), after).map(instant -> LocalDate.ofInstant(instant, zone)).orElse(null);
        return new MinutesContent(meeting.getTitle(), date, start.toString(), end.isBefore(start) ? null : end.toString(),
                meeting.getTimeZone(), meeting.getCreatedBy(), meeting.getMeetingType(),
                workflows.participantIds(context), "", agenda, List.of(), List.of(), List.of(), List.of(), next,
                next == null ? null : start.toString(), "");
    }

    /**
     * The content to keep. bases: the minutes' existing versions (the published one, the draft): their
     * action item ids, people and linked tasks are accepted as they were, so a revision can keep the
     * record as it stood (someone who has left, a bug the publisher can't see); a linked task that no
     * longer exists is unlinked. A new link must be a task of the project the user can see.
     */
    private MinutesContent normalize(MinutesContent content, Context context, LocalDate date, List<MinutesContent> bases) {
        Set<String> itemIds = new java.util.HashSet<>();
        Set<String> people = new java.util.HashSet<>();
        Set<String> linked = new java.util.HashSet<>();
        for (MinutesContent base : bases) {
            people.addAll(base.attendeeIds());
            people.add(base.organizerId());
            for (ActionItem item : base.actionItems()) {
                itemIds.add(item.id());
                people.add(item.ownerId());
                linked.add(item.taskId());
            }
        }
        people.remove(null);
        linked.remove(null);
        return MinutesRules.normalize(content, context.meeting(), context.project(), date, (taskId, field) -> {
            if (linked.contains(taskId)) {
                Task task = workflows.findTask(taskId);
                return task != null && task.getProjectId().equals(context.project().getId()) ? taskId : null;
            }
            try {
                return workflows.optionalTask(taskId, context.project(), field).getId();
            } catch (NotFoundException ex) {
                throw ValidationException.of(field, "This task doesn’t exist, or you can’t see it.");
            }
        }, itemIds, people);
    }

    /** The minutes' existing versions: the latest published one and the draft. */
    private List<MinutesContent> bases(Row row) {
        List<MinutesContent> bases = new ArrayList<>();
        if (row.isPublished()) {
            bases.add(parse(revisionJson(row.id(), row.revision())));
        }
        if (row.draft() != null) {
            bases.add(parse(row.draft()));
        }
        return bases;
    }

    /** The published action items now match the published content; an item keeps its progress. */
    private void syncItems(String minutesId, List<ActionItem> items, LocalDateTime now) {
        Set<String> keep = items.stream().map(ActionItem::id).collect(Collectors.toSet());
        for (String old : jdbc.queryForList("select id from meeting_minutes_action_items where minutes_id = ?",
                String.class, minutesId)) {
            if (!keep.contains(old)) {
                jdbc.update("delete from meeting_minutes_action_items where id = ?", old);
            }
        }
        for (int i = 0; i < items.size(); i++) {
            ActionItem item = items.get(i);
            // An item published before keeps its status and who set it (it changes on its own, without
            // revisions); a new item starts with the status it was written with.
            int updated = jdbc.update("update meeting_minutes_action_items set position = ?, title = ?, owner_id = ?,"
                    + " due_date = ?, task_id = ? where id = ? and minutes_id = ?", i, item.title(), item.ownerId(),
                    item.dueDate(), item.taskId(), item.id(), minutesId);
            if (updated == 0) {
                jdbc.update("insert into meeting_minutes_action_items (id, minutes_id, position, title, owner_id,"
                        + " due_date, status, task_id, status_updated_by, status_updated_at) values"
                        + " (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", item.id(), minutesId, i, item.title(), item.ownerId(),
                        item.dueDate(), item.status(), item.taskId(), workflows.me(), now);
            }
        }
    }

    /**
     * The content with each published action item's status as it is now (it may have changed since
     * publishing). lock: a locking read (in a change: the latest committed statuses, not the snapshot).
     */
    private MinutesContent withProgress(String minutesId, MinutesContent content, boolean lock) {
        Map<String, String> statuses = new HashMap<>();
        jdbc.query("select id, status from meeting_minutes_action_items where minutes_id = ?" + (lock ? " for update" : ""),
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> statuses.put(rs.getString(1), rs.getString(2)),
                minutesId);
        List<ActionItem> items = content.actionItems().stream()
                .map(item -> new ActionItem(item.id(), item.title(), item.description(), item.ownerId(), item.priority(),
                        item.dueDate(), statuses.getOrDefault(item.id(), item.status()), item.taskId()))
                .toList();
        return new MinutesContent(content.title(), content.date(), content.startTime(), content.endTime(),
                content.timeZone(), content.organizerId(), content.meetingType(), content.attendeeIds(),
                content.objectives(), content.agenda(), content.discussion(), content.observations(), content.decisions(),
                items, content.nextMeetingDate(), content.nextMeetingTime(), content.nextMeetingNote());
    }

    private Detail detail(Context context, Row stored) {
        // People who can't write the minutes see only what was published: not a revision in progress,
        // nor who saved a draft when.
        Row row = canWrite(context) ? stored : publishedOnly(stored);
        boolean canWrite = canWrite(context) && !context.meeting().isCancelled();
        boolean canManage = canManage(context) && !context.meeting().isCancelled();
        boolean open = !row.isArchived();
        RevisionView published = row.isPublished() ? revisionView(row.id(), row.revision(), context) : null;
        MinutesContent draft = canWrite(context) && row.draft() != null ? parse(row.draft()) : null;
        List<RevisionInfo> revisions = jdbc.query("select revision, published_by, published_at from"
                + " meeting_minutes_revisions where minutes_id = ? order by revision desc",
                (rs, n) -> new RevisionInfo(rs.getInt(1), rs.getString(2),
                        MeetingWorkflows.instant(rs.getObject(3, LocalDateTime.class))), row.id());
        List<ItemProgress> items = jdbc.query("select id, owner_id, status, status_updated_by, status_updated_at, task_id"
                + " from meeting_minutes_action_items where minutes_id = ? order by position", (rs, n) -> new ItemProgress(
                        rs.getString("id"), rs.getString("status"), rs.getString("status_updated_by"),
                        MeetingWorkflows.instant(rs.getObject("status_updated_at", LocalDateTime.class)),
                        open && !context.meeting().isCancelled() && rs.getString("task_id") == null
                                && canUpdateItem(context, rs.getString("owner_id"))), row.id());
        Set<String> taskIds = new LinkedHashSet<>();
        if (published != null) {
            published.content().actionItems().forEach(item -> taskIds.add(item.taskId()));
        }
        if (draft != null) {
            draft.actionItems().forEach(item -> taskIds.add(item.taskId()));
        }
        taskIds.remove(null);
        Permissions permissions = new Permissions(
                open && canWrite && row.draft() != null,
                open && canManage && row.draft() != null,
                open && canWrite && row.isPublished() && row.draft() == null,
                open && canWrite && row.isPublished() && row.draft() != null,
                open && !row.isPublished() && canWrite && (canManage || row.createdBy().equals(workflows.me())),
                open && canManage && row.isPublished(),
                canWrite(context) && row.draft() != null);
        List<Attachment> files = attachments.minutesFiles(context).stream()
                .filter(file -> row.date().equals(file.occurrenceDate())).toList();
        return new Detail(row.id(), row.meetingId(), row.date(), row.status(), row.revision(), row.version(),
                row.isPublished() && row.draft() != null, published, draft, revisions, items, tasks(taskIds, context),
                files, permissions, row.createdBy(), row.createdAt(), row.updatedBy(), row.updatedAt(), row.archivedBy(),
                row.archivedAt(), published == null ? List.of()
                        : decisions.numbersFor(row.id(), published.content().decisions()));
    }

    /** The linked tasks the signed-in user may see (bugs need Issues & Bugs), by id. */
    private Map<String, TaskRef> tasks(Set<String> ids, Context context) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        boolean seesBugs = workflows.has(context.project(), ProjectPermission.VIEW_BUGS);
        String marks = String.join(", ", java.util.Collections.nCopies(ids.size(), "?"));
        Map<String, TaskRef> result = new LinkedHashMap<>();
        jdbc.query("select t.id, t.project_id, t.task_key, t.title, t.type, t.status, b.status as bug_status from tasks t"
                + " left join bug_details b on b.task_id = t.id where t.id in (" + marks + ")",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    boolean bug = TaskMeta.BUG.equals(rs.getString("type"));
                    if (rs.getString("project_id").equals(context.project().getId()) && (!bug || seesBugs)) {
                        result.put(rs.getString("id"), new TaskRef(rs.getString("id"), rs.getString("task_key"),
                                rs.getString("title"), rs.getString("type"),
                                bug && rs.getString("bug_status") != null ? rs.getString("bug_status")
                                        : rs.getString("status")));
                    }
                }, ids.toArray());
        return result;
    }

    private RevisionView revisionView(String minutesId, int revision, Context context) {
        return jdbc.query("select content, published_by, published_at from meeting_minutes_revisions"
                + " where minutes_id = ? and revision = ?", (rs, n) -> new RevisionView(revision, parse(rs.getString(1)),
                        rs.getString(2), MeetingWorkflows.instant(rs.getObject(3, LocalDateTime.class))),
                minutesId, revision).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("This revision doesn’t exist."));
    }

    private String revisionJson(String minutesId, int revision) {
        return jdbc.queryForObject("select content from meeting_minutes_revisions where minutes_id = ? and revision = ?",
                String.class, minutesId, revision);
    }

    /** The row as people who can't write the minutes may see it: without the draft and its activity. */
    private static Row publishedOnly(Row row) {
        return new Row(row.id(), row.meetingId(), row.date(), row.status(), row.revision(), null, row.createdBy(),
                row.createdAt(), row.publishedBy(), row.publishedAt(), row.publishedBy(), row.publishedAt(),
                row.archivedBy(), row.archivedAt(), row.version());
    }

    private Summary summary(Row row) {
        return row == null ? null : new Summary(row.id(), row.status(), row.revision(),
                row.isPublished() && row.draft() != null, row.updatedBy(), row.updatedAt(), row.publishedBy(),
                row.publishedAt());
    }

    private Row find(String minutesId, boolean lock) {
        return jdbc.query(ROW_SQL + " where id = ?" + (lock ? " for update" : ""), this::row, minutesId).stream()
                .findFirst().orElseThrow(() -> new NotFoundException("These minutes no longer exist."));
    }

    private Row findByDate(String meetingId, LocalDate date, boolean lock) {
        return jdbc.query(ROW_SQL + " where meeting_id = ? and occurrence_date = ?" + (lock ? " for update" : ""),
                this::row, meetingId, date).stream().findFirst().orElse(null);
    }

    private Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(rs.getString("id"), rs.getString("meeting_id"), rs.getObject("occurrence_date", LocalDate.class),
                rs.getString("status"), rs.getInt("revision"), rs.getString("draft"), rs.getString("created_by"),
                MeetingWorkflows.instant(rs.getObject("created_at", LocalDateTime.class)), rs.getString("updated_by"),
                MeetingWorkflows.instant(rs.getObject("updated_at", LocalDateTime.class)), rs.getString("published_by"),
                MeetingWorkflows.instant(rs.getObject("published_at", LocalDateTime.class)), rs.getString("archived_by"),
                MeetingWorkflows.instant(rs.getObject("archived_at", LocalDateTime.class)), rs.getLong("version"));
    }

    private MinutesContent parse(String text) {
        return json.readValue(text, MinutesContent.class);
    }

    private void changed(Context context) {
        live.meetingMinutesChanged(context.project().getId(), context.meeting().getId());
    }

    /** The minutes in the Meetings page: the meeting opened on that date's minutes. */
    private static String minutesLink(Context context, LocalDate date) {
        return "/meetings/" + context.project().getKey() + "?meeting=" + context.meeting().getId() + "&minutes=" + date;
    }

    private String name(String userId) {
        return userId == null ? "Unknown" : users.findById(userId).map(User::getName).orElse("A former member");
    }

    /** A safe file name: letters, digits, spaces, dashes. */
    private static String fileName(String title) {
        String clean = title.replaceAll("[^\\p{L}\\p{N} _-]", "").trim().replaceAll("\\s+", " ");
        return clean.isEmpty() ? "Meeting" : Text.truncate(clean, 60);
    }

    /** What an export shows, with names in place of ids. */
    private MinutesDocument document(Context context, MinutesContent content, String revisionLabel, boolean draft,
            boolean archived) {
        Set<String> ids = new LinkedHashSet<>(content.attendeeIds());
        ids.add(content.organizerId());
        content.actionItems().forEach(item -> ids.add(item.ownerId()));
        ids.remove(null);
        Map<String, String> names = users.findAllById(ids).stream()
                .collect(Collectors.toMap(User::getId, User::getName, (a, b) -> a));
        Function<String, String> nameOf = id -> id == null ? "" : names.getOrDefault(id, "A former member");
        Map<String, TaskRef> tasks = tasks(content.actionItems().stream().map(ActionItem::taskId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new)), context);
        String when = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH).format(content.date())
                + (content.startTime() == null ? "" : " · " + content.startTime()
                        + (content.endTime() == null ? "" : "–" + content.endTime())) + " (" + content.timeZone() + ")";
        String next = content.nextMeetingDate() == null ? "" : DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy",
                Locale.ENGLISH).format(content.nextMeetingDate())
                + (content.nextMeetingTime() == null ? "" : " · " + content.nextMeetingTime());
        if (!Text.trim(content.nextMeetingNote()).isEmpty()) {
            next = next.isEmpty() ? content.nextMeetingNote() : next + " — " + content.nextMeetingNote();
        }
        List<MinutesDocument.Item> items = content.actionItems().stream().map(item -> new MinutesDocument.Item(
                item.title(), item.description(), nameOf.apply(item.ownerId()),
                item.dueDate() == null ? "" : item.dueDate().toString(), capitalize(item.priority()),
                item.taskId() != null && tasks.containsKey(item.taskId())
                        ? statusLabel(tasks.get(item.taskId()).status()) : statusLabel(item.status()),
                item.taskId() == null ? "" : tasks.containsKey(item.taskId()) ? tasks.get(item.taskId()).key() : "Linked"))
                .toList();
        return new MinutesDocument(context.project().getName(), content.title(), when, nameOf.apply(content.organizerId()),
                MeetingTypes.LABELS.getOrDefault(content.meetingType(), "Meeting"),
                content.attendeeIds().stream().map(nameOf).toList(), content.objectives(),
                content.agenda().stream().map(entry -> new MinutesDocument.Topic(entry.title(), entry.notes())).toList(),
                content.discussion(), content.observations(), content.decisions(), items, next, revisionLabel, draft,
                archived);
    }

    private static String capitalize(String text) {
        return text == null || text.isEmpty() ? "" : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String statusLabel(String status) {
        return capitalize(Objects.requireNonNullElse(status, "").replace('_', ' '));
    }
}
