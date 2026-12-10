package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.FieldErrors;
import com.devflow.common.ForbiddenException;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.meeting.MeetingAttachmentResponses.Attachment;
import com.devflow.meeting.MeetingAttachmentResponses.Download;
import com.devflow.meeting.MeetingAttachmentResponses.MeetingAttachments;
import com.devflow.meeting.MeetingWorkflows.Context;
import com.devflow.notification.NotificationService;
import com.devflow.notification.NotificationSubject;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Meeting attachments: files kept with a meeting, stored like bug attachments (details in
 * meeting_attachments, bytes in meeting_attachment_files, in the same transaction).
 *
 *   GET    /api/meetings/{meetingId}/attachments          meetings.view: the meeting's files, newest first
 *   POST   /api/meetings/{meetingId}/attachments          attach files (multipart, one "files" part each;
 *                                                          ?notify=false: don't tell anyone yet)
 *   POST   /api/meetings/{meetingId}/attachments/announce tell the people invited about files you attached
 *                                                          quietly { attachmentIds } (once per file)
 *   GET    /api/meeting-attachments/{id}                  meetings.view: one file's details
 *   GET    /api/meeting-attachments/{id}/content          meetings.view: the file (?download=true saves it)
 *   DELETE /api/meeting-attachments/{id}                  remove it (details and bytes)
 *
 * Who may do what (every check is made here; the frontend only hides what these refuse):
 *   see and download   whoever sees the meeting (its project, and Meetings in it)
 *   attach             meetings.manage, or meetings.participate and invited to it (or its organizer)
 *   remove             meetings.manage, or meetings.participate and the file's uploader or the organizer
 * A cancelled meeting's files can still be seen, but not added or removed (409, after the 403 for
 * someone who couldn't anyway). Files are read and checked before the meeting's row is locked; the
 * change itself runs under the lock (MeetingWorkflows.change), so the 20-per-meeting and same-file
 * checks see each other's results.
 *
 * Attaching is in the activity feed ("attached a file to", per upload), goes out live
 * ("meeting.attachments", with the meeting's id only), and notifies the people invited and the
 * organizer ("meeting_file", Settings > Notifications, "Meetings and calls"; never the uploader, and
 * only people who still see the meeting): once per upload, or, when the files were attached quietly
 * (DevFlow's page sends them one by one so each can be followed and cancelled), once for all of them
 * when they're announced. Each file is announced once (announced_at). Removing a file is in the feed
 * and goes out live; nobody is notified.
 */
@Service
public class MeetingAttachmentService {

    /** activity.target is VARCHAR(60); meeting titles can be 80 characters. */
    private static final int ACTIVITY_TARGET_MAX = 60;

    private final MeetingWorkflows workflows;
    private final MeetingAttachmentRepository attachments;
    private final MeetingAttachmentFileRepository files;
    private final ActivityService activity;
    private final NotificationService notifications;
    private final LiveUpdates live;
    private final TimeSource time;
    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;

    public MeetingAttachmentService(MeetingWorkflows workflows, MeetingAttachmentRepository attachments,
            MeetingAttachmentFileRepository files, ActivityService activity, NotificationService notifications,
            LiveUpdates live, TimeSource time, JdbcTemplate jdbc, EntityManager entityManager) {
        this.workflows = workflows;
        this.attachments = attachments;
        this.files = files;
        this.activity = activity;
        this.notifications = notifications;
        this.live = live;
        this.time = time;
        this.jdbc = jdbc;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public MeetingAttachments list(String meetingId) {
        return response(workflows.read(meetingId, null));
    }

    @Transactional(readOnly = true)
    public Attachment get(String attachmentId) {
        MeetingAttachment attachment = find(attachmentId);
        return toResponse(attachment, workflows.read(attachment.getMeetingId(), null));
    }

    /** The file, for whoever sees its meeting: 404 when it (or its bytes) are gone. */
    @Transactional(readOnly = true)
    public Download download(String attachmentId) {
        MeetingAttachment attachment = find(attachmentId);
        workflows.read(attachment.getMeetingId(), null);
        MeetingAttachmentFile file = files.findById(attachmentId)
                .orElseThrow(() -> new NotFoundException("This file is no longer available."));
        boolean saveOnly = MeetingAttachmentRules.DOWNLOAD_ONLY
                .contains(MeetingAttachmentRules.extension(attachment.getName()));
        return new Download(attachment.getName(), attachment.getContentType(), file.getContent(), saveOnly);
    }

    /**
     * Attaches these files (all or none): returns the meeting's files as they are now. Who may attach is
     * checked first; then each file is checked and read before the meeting is locked, so a large or
     * refused upload never holds up other changes to the meeting (the first file refused for its
     * contents stops the reading). Under the lock, the 20 per meeting and the same-file check are made
     * again against what's saved now.
     */
    @Transactional
    public MeetingAttachments upload(String meetingId, List<MultipartFile> uploads, boolean notify) {
        Context context = store(meetingId, uploads, notify, null, this::requireUpload);
        return response(context);
    }

    /**
     * Uploads minutes documents for one meeting date (PDF, .docx or text), for MeetingMinutesService, which
     * has checked the date: allowed checks who may (organizers and meetings managers). Returns the names
     * stored. Nobody is notified here: the minutes service tells people.
     */
    @Transactional
    public List<String> uploadMinutes(String meetingId, java.time.LocalDate date, List<MultipartFile> uploads,
            java.util.function.Consumer<Context> allowed) {
        List<String> names = new ArrayList<>();
        store(meetingId, uploads, false, date, context -> allowed.accept(context), names);
        return names;
    }

    private Context store(String meetingId, List<MultipartFile> uploads, boolean notify, java.time.LocalDate minutesDate,
            java.util.function.Consumer<Context> allowed) {
        return store(meetingId, uploads, notify, minutesDate, allowed, new ArrayList<>());
    }

    /** Stores the files (all or none) as the meeting's files, or as minutes documents of minutesDate. */
    private Context store(String meetingId, List<MultipartFile> uploads, boolean notify, java.time.LocalDate minutesDate,
            java.util.function.Consumer<Context> allowed, List<String> names) {
        allowed.accept(workflows.read(meetingId, null));
        List<Checked> checked = readFiles(meetingId, uploads, minutesDate != null ? MeetingAttachment.MINUTES
                : MeetingAttachment.FILE);

        Context context = workflows.change(meetingId, null); // locked; 404 when gone, 409 when cancelled
        allowed.accept(context);
        Meeting meeting = context.meeting();
        FieldErrors errors = new FieldErrors();
        String category = minutesDate == null ? MeetingAttachment.FILE : MeetingAttachment.MINUTES;
        String full = tooMany(attachments.countByMeetingIdAndCategory(meeting.getId(), category), checked.size());
        if (full != null) {
            errors.add("files", full);
        }
        for (Checked file : checked) {
            if (attachments.existsByMeetingIdAndCategoryAndContentSha256(meeting.getId(), category, file.hash())) {
                errors.add("files." + file.index(), file.name() + " is already attached to this meeting.");
            }
        }
        errors.throwIfAny();

        Instant now = time.now();
        for (int i = 0; i < checked.size(); i++) {
            Checked file = checked.get(i);
            // A millisecond apart, in the order they were chosen (the list shows the newest first).
            MeetingAttachment attachment = new MeetingAttachment(Ids.newId("ma"), meeting.getId(), file.name(),
                    MeetingAttachmentRules.CONTENT_TYPES.get(MeetingAttachmentRules.extension(file.name())),
                    file.content().length, file.hash(), workflows.me(), now.plusMillis(i),
                    notify || minutesDate != null ? now : null,
                    minutesDate == null ? MeetingAttachment.FILE : MeetingAttachment.MINUTES, minutesDate);
            // persist, not save(): the ids are assigned, and save() would merge (a select and a copy of the bytes).
            entityManager.persist(attachment);
            entityManager.persist(new MeetingAttachmentFile(attachment.getId(), file.content()));
            names.add(file.name());
        }

        String what = names.size() == 1 ? "a file" : names.size() + " files";
        String list = Text.truncate(String.join(", ", names), 255);
        activity.recordForMeeting(context.project().getId(), meeting.getId(),
                minutesDate == null ? "attached " + what + " to" : "uploaded minutes for",
                Text.truncate(meeting.getTitle(), ACTIVITY_TARGET_MAX), list);
        if (notify && minutesDate == null) {
            tell(context, names);
        }
        if (minutesDate == null) {
            live.meetingAttachmentsChanged(context.project().getId(), meeting.getId());
        } else {
            live.meetingMinutesChanged(context.project().getId(), meeting.getId());
        }
        return context;
    }

    /** The meeting's uploaded minutes documents (for MeetingMinutesService), newest first. */
    @Transactional(readOnly = true)
    public List<Attachment> minutesFiles(Context context) {
        return attachments.findByMeetingIdAndCategoryOrderByCreatedAtDescIdDesc(context.meeting().getId(),
                MeetingAttachment.MINUTES).stream().map(attachment -> toResponse(attachment, context)).toList();
    }

    /**
     * Tells the people invited (and the organizer) about files the signed-in user attached to this
     * meeting quietly, in one notification: only their own files of this meeting not yet announced count
     * (others are ignored, so nothing is told twice and nobody announces someone else's files).
     */
    @Transactional
    public void announce(String meetingId, List<String> attachmentIds) {
        requireUpload(workflows.read(meetingId, null));
        List<String> ids = MeetingWorkflows.distinct(attachmentIds);
        if (ids.isEmpty()) {
            throw ValidationException.of("attachmentIds", "Choose the files to announce.");
        }
        if (ids.size() > MeetingAttachmentRules.MAX_PER_MEETING) {
            throw ValidationException.of("attachmentIds",
                    "Announce up to " + MeetingAttachmentRules.MAX_PER_MEETING + " files at a time.");
        }
        Context context = workflows.change(meetingId, null); // locked: two announcements can't both claim a file
        requireUpload(context);
        List<MeetingAttachment> files = attachments.findAllById(ids).stream()
                .filter(file -> file.getMeetingId().equals(meetingId) && file.getUploadedById().equals(workflows.me())
                        && file.getAnnouncedAt() == null && !file.isMinutes())
                .sorted(java.util.Comparator.comparing(MeetingAttachment::getCreatedAt))
                .toList();
        if (files.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("update meeting_attachments set announced_at = ? where id = ? and announced_at is null",
                files.stream().map(file -> new Object[] {MeetingWorkflows.utc(time.now()), file.getId()}).toList());
        tell(context, files.stream().map(MeetingAttachment::getName).toList());
    }

    /** Removes the file (its details and bytes). Who may is checked before the meeting is locked. */
    @Transactional
    public void delete(String attachmentId) {
        MeetingAttachment attachment = find(attachmentId);
        requireDelete(workflows.read(attachment.getMeetingId(), null), attachment);
        Context context = workflows.change(attachment.getMeetingId(), null); // locked; 409 when cancelled
        requireDelete(context, attachment);
        if (attachment.isMinutes() && !jdbc.queryForList("select id from meeting_minutes where meeting_id = ?"
                + " and occurrence_date = ? and status = 'archived'", String.class, attachment.getMeetingId(),
                attachment.getOccurrenceDate()).isEmpty()) {
            throw new com.devflow.common.ConflictException("These minutes are archived, so their documents stay.");
        }
        // The meeting is locked, so this is the only removal of it now: 0 rows means it's already gone.
        // Its bytes go with it (ON DELETE CASCADE).
        if (jdbc.update("delete from meeting_attachments where id = ?", attachment.getId()) == 0) {
            throw new NotFoundException("This file was already removed.");
        }
        activity.recordForMeeting(context.project().getId(), context.meeting().getId(),
                attachment.isMinutes() ? "removed minutes from" : "removed a file from",
                Text.truncate(context.meeting().getTitle(), ACTIVITY_TARGET_MAX),
                Text.truncate(attachment.getName(), 255));
        if (attachment.isMinutes()) {
            live.meetingMinutesChanged(context.project().getId(), context.meeting().getId());
        } else {
            live.meetingAttachmentsChanged(context.project().getId(), context.meeting().getId());
        }
    }

    // ---------- Helpers ----------

    /** One notification to each person invited and the organizer (never the signed-in user). */
    private void tell(Context context, List<String> names) {
        Meeting meeting = context.meeting();
        String what = names.size() == 1 ? "a file" : names.size() + " files";
        String list = Text.truncate(String.join(", ", names), 255);
        Set<String> told = new LinkedHashSet<>(workflows.participantIds(context));
        told.add(meeting.getCreatedBy());
        for (String userId : told) {
            notifications.notify(userId, "meeting_file", context.project().getId(), "attached " + what + " to",
                    Text.truncate(meeting.getTitle(), 60), list, NotificationSubject.meeting(meeting.getId()));
        }
    }

    /** A file that passed every check, with its position among the request's parts (for errors). */
    private record Checked(int index, String name, byte[] content, String hash) {
    }

    /**
     * The request's files, checked and read: 400 for none, too many, or any file refused (each error
     * names the file's position among the parts sent: "files.2"). Names and sizes are checked for all of
     * them before any is read; reading stops at the first file whose contents are refused.
     */
    private List<Checked> readFiles(String meetingId, List<MultipartFile> uploads, String category) {
        boolean minutes = MeetingAttachment.MINUTES.equals(category);
        List<MultipartFile> parts = uploads == null ? List.of() : uploads;
        List<Integer> chosen = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            MultipartFile part = parts.get(i);
            if (!part.isEmpty() || !MeetingAttachmentRules.cleanName(part.getOriginalFilename()).isEmpty()) {
                chosen.add(i);
            }
        }
        FieldErrors errors = new FieldErrors();
        if (chosen.isEmpty()) {
            errors.add("files", "Choose a file to attach.");
        } else if (chosen.size() > MeetingAttachmentRules.MAX_PER_UPLOAD) {
            errors.add("files", "Attach up to " + MeetingAttachmentRules.MAX_PER_UPLOAD + " files at a time.");
        } else {
            String full = tooMany(attachments.countByMeetingIdAndCategory(meetingId, category), chosen.size());
            if (full != null) {
                errors.add("files", full);
            }
        }
        errors.throwIfAny();

        for (int i : chosen) {
            MultipartFile part = parts.get(i);
            String name = MeetingAttachmentRules.cleanName(part.getOriginalFilename());
            String problem = minutes ? MeetingAttachmentRules.checkMinutes(name) : null;
            if (problem == null) {
                problem = MeetingAttachmentRules.check(name, part.getSize());
            }
            if (problem != null) {
                errors.add("files." + i, problem);
            }
        }
        errors.throwIfAny();

        List<Checked> checked = new ArrayList<>();
        Set<String> hashes = new HashSet<>();
        for (int i : chosen) {
            MultipartFile part = parts.get(i);
            String name = MeetingAttachmentRules.cleanName(part.getOriginalFilename());
            byte[] content;
            try {
                content = part.getBytes();
            } catch (IOException ex) {
                throw ValidationException.of("files." + i, "Couldn’t read " + name + ". Try attaching it again.");
            }
            String problem = MeetingAttachmentRules.checkContent(name, content);
            if (problem != null) {
                throw ValidationException.of("files." + i, problem);
            }
            String hash = sha256(content);
            if (!hashes.add(hash)) {
                throw ValidationException.of("files." + i, name + " is in this upload twice.");
            }
            checked.add(new Checked(i, name, content, hash));
        }
        return checked;
    }

    /** Why `adding` more files don't fit beside the `existing` ones (null when they do). */
    private static String tooMany(long existing, int adding) {
        if (existing + adding <= MeetingAttachmentRules.MAX_PER_MEETING) {
            return null;
        }
        long left = Math.max(0, MeetingAttachmentRules.MAX_PER_MEETING - existing);
        return "A meeting can have up to " + MeetingAttachmentRules.MAX_PER_MEETING + " files ("
                + (left == 0 ? "this one has them all" : "this one can take " + left + " more") + ").";
    }

    /**
     * Removing: meetings.manage, or meetings.participate and the uploader or the organizer; a minutes
     * document, only organizers and meetings managers (403 otherwise).
     */
    private void requireDelete(Context context, MeetingAttachment attachment) {
        if (canDelete(context, attachment)) {
            return;
        }
        if (attachment.isMinutes()) {
            workflows.require(context.project(), ProjectPermission.PARTICIPATE_MEETINGS,
                    MeetingWorkflows.PARTICIPATE_MESSAGE);
            throw new ForbiddenException("Only the organizer or someone who schedules meetings can remove minutes.");
        }
        workflows.require(context.project(), ProjectPermission.PARTICIPATE_MEETINGS,
                MeetingWorkflows.PARTICIPATE_MESSAGE);
        throw new ForbiddenException("Only whoever attached " + attachment.getName()
                + ", the meeting’s organizer, or someone who schedules meetings can remove it.");
    }

    private MeetingAttachment find(String attachmentId) {
        return attachments.findById(attachmentId)
                .orElseThrow(() -> new NotFoundException("This file is no longer available."));
    }

    /** Attaching: meetings.manage, or meetings.participate and invited (or the organizer). */
    private void requireUpload(Context context) {
        if (workflows.has(context.project(), ProjectPermission.MANAGE_MEETINGS)) {
            return;
        }
        workflows.require(context.project(), ProjectPermission.PARTICIPATE_MEETINGS,
                MeetingWorkflows.PARTICIPATE_MESSAGE);
        if (!workflows.isParticipant(context) && !workflows.isOrganizer(context.meeting())) {
            throw new ForbiddenException("You aren’t invited to “" + context.meeting().getTitle()
                    + "”, so you can’t attach files to it.");
        }
    }

    private boolean canUpload(Context context) {
        if (context.meeting().isCancelled()) {
            return false;
        }
        if (workflows.has(context.project(), ProjectPermission.MANAGE_MEETINGS)) {
            return true;
        }
        return workflows.has(context.project(), ProjectPermission.PARTICIPATE_MEETINGS)
                && (workflows.isParticipant(context) || workflows.isOrganizer(context.meeting()));
    }

    /** Removing: meetings.manage, or meetings.participate and the uploader or the organizer. */
    private boolean canDelete(Context context, MeetingAttachment attachment) {
        if (attachment.isMinutes()) {
            return workflows.organizesOrManages(context);
        }
        if (workflows.has(context.project(), ProjectPermission.MANAGE_MEETINGS)) {
            return true;
        }
        return workflows.has(context.project(), ProjectPermission.PARTICIPATE_MEETINGS)
                && (attachment.getUploadedById().equals(workflows.me()) || workflows.isOrganizer(context.meeting()));
    }

    private MeetingAttachments response(Context context) {
        List<Attachment> items = attachments.findByMeetingIdAndCategoryOrderByCreatedAtDescIdDesc(context.meeting().getId(),
                MeetingAttachment.FILE)
                .stream().map(attachment -> toResponse(attachment, context)).collect(Collectors.toList());
        return new MeetingAttachments(context.meeting().getId(), canUpload(context),
                MeetingAttachmentRules.MAX_PER_MEETING, MeetingAttachmentRules.MAX_PER_UPLOAD,
                MeetingAttachmentRules.MAX_FILE_MB, items);
    }

    private Attachment toResponse(MeetingAttachment attachment, Context context) {
        String url = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/meeting-attachments/{id}/content").buildAndExpand(attachment.getId()).toUriString();
        return new Attachment(attachment.getId(), attachment.getMeetingId(), attachment.getName(),
                MeetingAttachmentRules.extension(attachment.getName()), attachment.getContentType(),
                attachment.getSize(), attachment.getUploadedById(), attachment.getCreatedAt(), url,
                url + "?download=true", MeetingAttachmentRules.preview(attachment.getName()),
                !context.meeting().isCancelled() && canDelete(context, attachment), attachment.getCategory(),
                attachment.getOccurrenceDate());
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is always available", ex);
        }
    }
}
