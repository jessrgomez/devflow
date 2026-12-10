package com.devflow.meeting;

import com.devflow.activity.ActivityService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.ProjectPermission;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import com.devflow.meeting.MeetingTemplateResponses.Template;
import com.devflow.meeting.MeetingTemplateResponses.TemplateList;
import com.devflow.meeting.MeetingTemplateResponses.TemplateRequest;
import com.devflow.meeting.MeetingValidator.AgendaInput;
import com.devflow.project.Project;
import com.devflow.project.ProjectService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Meeting templates: a project's saved meeting setups, to schedule a meeting from (the form fills in
 * from one; the meeting keeps no link to it). Whoever sees Meetings (meetings.view) sees the project's
 * templates; whoever may schedule meetings (meetings.manage) creates, edits and deletes them. Every
 * check is made here, on the server.
 *
 * The fields follow the meeting form's rules (MeetingValidator: title, description, agenda, length,
 * repeat, time zone, who's invited, link), plus a name unique in the project, what it's for and an
 * optional usual start time. Saving and deleting are in the activity feed and go out live
 * ("meeting.templates"); nobody is notified.
 */
@Service
public class MeetingTemplateService {

    static final int NAME_MAX = 80;
    static final int PURPOSE_MAX = 500;
    /** The most templates a project keeps. */
    static final int MAX_PER_PROJECT = 50;

    private static final Pattern START_TIME = Pattern.compile("([01]\\d|2[0-3]):([0-5]\\d)");
    private static final DateTimeFormatter HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm");
    private static final String SELECT = "select id, project_id, name, purpose, meeting_type, title, agenda,"
            + " agenda_items, duration_minutes, repeat_rule, start_time, time_zone, all_members, attendee_ids, url,"
            + " created_by, created_at, updated_by, updated_at, version from meeting_templates";

    private final ProjectService projects;
    private final AccessPolicy access;
    private final ActivityService activity;
    private final LiveUpdates live;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public MeetingTemplateService(ProjectService projects, AccessPolicy access, ActivityService activity,
            LiveUpdates live, CurrentUser currentUser, TimeSource time, JdbcTemplate jdbc, JsonMapper json) {
        this.projects = projects;
        this.access = access;
        this.activity = activity;
        this.live = live;
        this.currentUser = currentUser;
        this.time = time;
        this.jdbc = jdbc;
        this.json = json;
    }

    // ---------- Reading ----------

    @Transactional(readOnly = true)
    public TemplateList list(String projectId) {
        Project project = projects.requireVisible(projectId, ProjectPermission.VIEW_MEETINGS);
        List<Template> items = jdbc.query(SELECT + " where project_id = ? order by name, id", this::template,
                project.getId());
        return new TemplateList(project.getId(), items, access.has(project, ProjectPermission.MANAGE_MEETINGS));
    }

    @Transactional(readOnly = true)
    public Template get(String templateId) {
        Template template = find(templateId, false);
        projects.requireVisible(template.projectId(), ProjectPermission.VIEW_MEETINGS);
        return template;
    }

    // ---------- Changing ----------

    @Transactional
    public Template create(String projectId, TemplateRequest request) {
        Project project = requireManage(projects.require(projectId));
        lockProject(project.getId());
        Fields fields = validate(request, project);
        Integer count = jdbc.queryForObject("select count(*) from meeting_templates where project_id = ?",
                Integer.class, project.getId());
        if (count != null && count >= MAX_PER_PROJECT) {
            throw new ConflictException("A project can keep up to " + MAX_PER_PROJECT
                    + " meeting templates. Delete one you no longer use first.");
        }
        String id = Ids.newId("mt");
        LocalDateTime now = utcNow();
        try {
            jdbc.update("insert into meeting_templates (id, project_id, name, purpose, meeting_type, title, agenda,"
                    + " agenda_items, duration_minutes, repeat_rule, start_time, time_zone, all_members, attendee_ids,"
                    + " url, created_by, created_at, updated_by, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,"
                    + " ?, ?, ?, ?, ?, ?, ?)", id, project.getId(), fields.name(), fields.purpose(),
                    fields.meetingType(), fields.title(), fields.agenda(), fields.agendaJson(), fields.duration(),
                    fields.repeat(), fields.startTime(), fields.timeZone(), fields.allMembers(),
                    fields.attendeesJson(), fields.url(), currentUser.id(), now, currentUser.id(), now);
        } catch (DuplicateKeyException taken) {
            throw nameTaken();
        }
        activity.record(project.getId(), "meeting", "created meeting template", Text.truncate(fields.name(), 60),
                null);
        live.meetingTemplatesChanged(project.getId());
        return find(id, false);
    }

    /** Replaces the template. {@code expectedVersion} (If-Match): 409 with the current one when it changed since. */
    @Transactional
    public Template update(String templateId, TemplateRequest request, Long expectedVersion) {
        Template current = lockedTemplate(templateId, expectedVersion);
        Project project = projects.require(current.projectId());
        Fields fields = validate(request, project);
        try {
            jdbc.update("update meeting_templates set name = ?, purpose = ?, meeting_type = ?, title = ?, agenda = ?,"
                    + " agenda_items = ?, duration_minutes = ?, repeat_rule = ?, start_time = ?, time_zone = ?,"
                    + " all_members = ?, attendee_ids = ?, url = ?, updated_by = ?, updated_at = ?,"
                    + " version = version + 1 where id = ?", fields.name(), fields.purpose(), fields.meetingType(),
                    fields.title(), fields.agenda(), fields.agendaJson(), fields.duration(), fields.repeat(),
                    fields.startTime(), fields.timeZone(), fields.allMembers(), fields.attendeesJson(), fields.url(),
                    currentUser.id(), utcNow(), current.id());
        } catch (DuplicateKeyException taken) {
            throw nameTaken();
        }
        activity.record(project.getId(), "meeting", "edited meeting template", Text.truncate(fields.name(), 60),
                current.name().equals(fields.name()) ? null
                        : Text.truncate("renamed from “" + current.name() + "”", 255));
        live.meetingTemplatesChanged(project.getId());
        return find(current.id(), false);
    }

    /** Deletes the template; meetings scheduled from it stay as they are. */
    @Transactional
    public void delete(String templateId, Long expectedVersion) {
        Template current = lockedTemplate(templateId, expectedVersion);
        jdbc.update("delete from meeting_templates where id = ?", current.id());
        activity.record(current.projectId(), "meeting", "deleted meeting template", Text.truncate(current.name(), 60),
                null);
        live.meetingTemplatesChanged(current.projectId());
    }

    // ---------- Rules ----------

    /** A request's values, checked and ready to store. */
    private record Fields(String name, String purpose, String meetingType, String title, String agenda,
            String agendaJson, int duration, String repeat, LocalTime startTime, String timeZone, boolean allMembers,
            String attendeesJson, String url) {
    }

    private Fields validate(TemplateRequest request, Project project) {
        TemplateRequest in = request == null
                ? new TemplateRequest(null, null, null, null, null, null, null, null, null, null, null, null, null)
                : request;
        FieldErrors errors = new FieldErrors();

        String name = Text.trim(in.name());
        if (name.isEmpty()) {
            errors.add("name", "Enter a name for the template.");
        } else if (name.length() > NAME_MAX) {
            errors.add("name", "Keep the name under " + NAME_MAX + " characters.");
        }
        String purpose = Text.trim(in.purpose());
        if (purpose.length() > PURPOSE_MAX) {
            errors.add("purpose", "Keep it under " + PURPOSE_MAX + " characters.");
        }

        String meetingType = in.meetingType() == null ? MeetingTypes.GENERAL : Text.trim(in.meetingType());
        if (!MeetingTypes.isValid(meetingType)) {
            errors.add("meetingType", "Choose the kind of meeting.");
        }
        String title = Text.trim(in.title());
        if (title.isEmpty()) {
            errors.add("title", "Enter a title.");
        } else if (title.length() < MeetingValidator.TITLE_MIN) {
            errors.add("title", "Use at least " + MeetingValidator.TITLE_MIN + " characters.");
        } else if (title.length() > MeetingValidator.TITLE_MAX) {
            errors.add("title", "Keep the title under " + MeetingValidator.TITLE_MAX + " characters.");
        }
        String agenda = Text.trim(in.agenda());
        if (agenda.length() > MeetingValidator.AGENDA_MAX) {
            errors.add("agenda", "Keep the description under " + MeetingValidator.AGENDA_MAX + " characters.");
        }
        List<AgendaInput> items = MeetingValidator.agendaInputs(in.agendaItems());
        MeetingValidator.validateAgenda(errors, items);

        int duration = in.durationMinutes() == null ? 0 : in.durationMinutes();
        if (duration < MeetingValidator.DURATION_MIN || duration > MeetingValidator.DURATION_MAX) {
            errors.add("durationMinutes", "Choose a length between 5 minutes and 8 hours.");
        }
        String repeat = Text.trim(in.repeat());
        if (MeetingOccurrences.Repeat.fromValue(repeat).isEmpty()) {
            errors.add("repeat", "Choose how often it repeats.");
        }

        String timeZone = MeetingValidator.parseZone(in.timeZone());
        if (timeZone == null) {
            errors.add("timeZone", "Choose a time zone.");
        }
        LocalTime startTime = null;
        String startText = Text.trim(in.startTime());
        if (!startText.isEmpty()) {
            if (START_TIME.matcher(startText).matches()) {
                startTime = LocalTime.parse(startText, HOUR_MINUTE);
            } else {
                errors.add("startTime", "Enter a time like 09:30, or leave it empty.");
            }
        }

        boolean allMembers = !Boolean.FALSE.equals(in.allMembers());
        List<String> attendees = List.of();
        if (!allMembers) {
            attendees = distinct(in.attendeeIds());
            if (attendees.isEmpty()) {
                errors.add("attendeeIds", "Choose who’s invited.");
            } else if (!project.getMemberIds().containsAll(attendees)) {
                errors.add("attendeeIds", "Choose people from this project.");
            }
        }

        String url = Text.trimToNull(in.url());
        if (url != null) {
            String problem = MeetingLinks.check(url);
            if (problem != null) {
                errors.add("url", problem);
            }
        }
        errors.throwIfAny();

        List<AgendaItem> agendaItems = items.stream()
                .map(item -> new AgendaItem(item.title(), item.description(), item.durationMinutes()))
                .toList();
        return new Fields(name, purpose, meetingType, title, agenda, json.writeValueAsString(agendaItems), duration,
                repeat, startTime, timeZone, allMembers, json.writeValueAsString(attendees), url);
    }

    private static ValidationException nameTaken() {
        return ValidationException.of("name", "This project already has a template with this name.");
    }

    // ---------- Helpers ----------

    private Project requireManage(Project project) {
        access.requireModule(project, ProjectPermission.VIEW_MEETINGS);
        access.require(project, ProjectPermission.MANAGE_MEETINGS, MeetingService.MANAGE_MESSAGE);
        return project;
    }

    /** The template, locked, for a change by someone who may manage it, at the version they edited. */
    private Template lockedTemplate(String templateId, Long expectedVersion) {
        Template peek = find(templateId, false);
        requireManage(projects.require(peek.projectId()));
        Template current = find(templateId, true);
        if (expectedVersion != null && expectedVersion != current.version()) {
            throw ConflictException.outdated("Someone changed the template “" + current.name()
                    + "” after you opened it. Check it again before you save.", current);
        }
        return current;
    }

    private Template find(String templateId, boolean lock) {
        List<Template> found = jdbc.query(SELECT + " where id = ?" + (lock ? " for update" : ""), this::template,
                templateId);
        if (found.isEmpty()) {
            throw new NotFoundException("This meeting template no longer exists.");
        }
        return found.get(0);
    }

    private void lockProject(String projectId) {
        jdbc.queryForList("select id from projects where id = ? for update", String.class, projectId);
    }

    private Template template(ResultSet rs, int row) throws SQLException {
        LocalTime start = rs.getObject("start_time", LocalTime.class);
        return new Template(rs.getString("id"), rs.getString("project_id"), rs.getString("name"),
                rs.getString("purpose"), rs.getString("meeting_type"), rs.getString("title"), rs.getString("agenda"),
                List.of(json.readValue(rs.getString("agenda_items"), AgendaItem[].class)),
                rs.getInt("duration_minutes"), rs.getString("repeat_rule"),
                start == null ? null : HOUR_MINUTE.format(start), rs.getString("time_zone"),
                rs.getBoolean("all_members"), List.of(json.readValue(rs.getString("attendee_ids"), String[].class)),
                rs.getString("url"), rs.getString("created_by"),
                rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getString("updated_by"),
                rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getLong("version"));
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(time.now(), ZoneOffset.UTC);
    }

    private static List<String> distinct(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        ids.stream().map(Text::trimToNull).filter(Objects::nonNull).forEach(unique::add);
        return List.copyOf(unique);
    }
}
