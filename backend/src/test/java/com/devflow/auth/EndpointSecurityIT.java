package com.devflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Every endpoint of the API, checked from the outside (Phase 7):
 *   - the list below is complete: a new endpoint fails the first test until it's added here
 *   - without a session, every protected endpoint answers 401 in the problem format
 *   - someone on no project gets nothing of a project from any endpoint (403 or 404)
 *   - a viewer changes nothing in their project, a member nothing workspace-wide
 * and the rules the frontend can't be trusted with: ids and roles in request bodies, the last
 * admin, account removal, who sees whose email, and the audit of membership changes.
 */
class EndpointSecurityIT extends ApiIntegrationTest {

    /** Leo Park: a member on no project (deactivated in the demo; reactivated by the tests that use him). */
    private static final String OUTSIDER = "u-7";

    /** Who an endpoint is for, which decides what each kind of person should get. */
    enum Scope {
        /** Reads one project's data. */
        PROJECT_READ,
        /** Changes one project's data. */
        PROJECT_WRITE,
        /** Marks something read for yourself (viewers may). */
        READ_MARK,
        /** Starts a call on the project's call link (viewers may: it changes nothing in the project). */
        PROJECT_CALL,
        /** About yourself, or lists already filtered to what you can see. */
        PERSONAL,
        /** Managers and admins (creating projects). */
        MANAGERS,
        /** Admins only (accounts, audit log). */
        ADMIN
    }

    record Endpoint(HttpMethod method, String pattern, String url, String body, Scope scope, boolean withFile) {

        String key() {
            return method.name() + " " + pattern;
        }

        AbstractMockHttpServletRequestBuilder<?> build() {
            if (withFile) {
                return multipart(method, url).file(new MockMultipartFile("files", "note.txt", "text/plain",
                        "x".getBytes()));
            }
            AbstractMockHttpServletRequestBuilder<?> builder = request(method, url);
            return body == null ? builder : builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
    }

    private static Endpoint e(String method, String pattern, String url, String body, Scope scope) {
        return new Endpoint(HttpMethod.valueOf(method), pattern, url, body, scope, false);
    }

    /** Open without a session (each checks a token or signature of its own where it changes something). */
    private static final Set<String> PUBLIC = Set.of("GET /api/auth/session", "POST /api/auth/login",
            "GET /api/health", "POST /api/integrations/deployments", "POST /api/integrations/github",
            // The Android app: a password or refresh token in the body (DeviceAuthIT).
            "POST /api/auth/device/login", "POST /api/auth/device/refresh", "POST /api/auth/device/logout");

    /** Every protected endpoint, with a sample request on Customer Portal (WEB) records. */
    private static final List<Endpoint> PROTECTED = List.of(
            e("GET", "/api/projects/{projectId}/activity", "/api/projects/p-web/activity", null, Scope.PROJECT_READ),
            e("GET", "/api/admin/audit-log", "/api/admin/audit-log", null, Scope.ADMIN),
            e("PUT", "/api/auth/password", "/api/auth/password",
                    "{\"currentPassword\": \"wrong\", \"newPassword\": \"Another-pass-2026\"}", Scope.PERSONAL),
            e("POST", "/api/auth/device/sign-out-others", "/api/auth/device/sign-out-others", null, Scope.PERSONAL),
            e("POST", "/api/auth/device/live-ticket", "/api/auth/device/live-ticket", null, Scope.PERSONAL),
            e("GET", "/api/bugs", "/api/bugs?projectId=all", null, Scope.PERSONAL),
            e("POST", "/api/projects/{projectId}/bugs", "/api/projects/p-web/bugs", "{\"title\": \"Sneaky bug\"}",
                    Scope.PROJECT_WRITE),
            e("GET", "/api/bugs/{key}", "/api/bugs/WEB-127", null, Scope.PROJECT_READ),
            e("PATCH", "/api/bugs/{key}", "/api/bugs/WEB-127", "{\"title\": \"Changed by someone\"}",
                    Scope.PROJECT_WRITE),
            e("POST", "/api/bugs/{key}/transitions", "/api/bugs/WEB-127/transitions", "{\"action\": \"triage\"}",
                    Scope.PROJECT_WRITE),
            e("GET", "/api/bugs/{key}/history", "/api/bugs/WEB-127/history", null, Scope.PROJECT_READ),
            new Endpoint(HttpMethod.POST, "/api/bugs/{key}/attachments", "/api/bugs/WEB-127/attachments", null,
                    Scope.PROJECT_WRITE, true),
            e("GET", "/api/bug-attachments/{attachmentId}/content", "/api/bug-attachments/ba-none/content", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/projects/{projectId}/channels", "/api/projects/p-web/channels", null, Scope.PROJECT_READ),
            e("POST", "/api/projects/{projectId}/channels", "/api/projects/p-web/channels", "{\"name\": \"sneaky\"}",
                    Scope.PROJECT_WRITE),
            e("PUT", "/api/channels/{channelId}/members", "/api/channels/c-web-leads/members",
                    "{\"memberIds\": [\"u-4\", \"u-7\"]}", Scope.PROJECT_WRITE),
            e("GET", "/api/projects/{projectId}/discussions", "/api/projects/p-web/discussions", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/channels/{channelId}/messages", "/api/channels/c-web-general/messages", null,
                    Scope.PROJECT_READ),
            e("POST", "/api/channels/{channelId}/messages", "/api/channels/c-web-general/messages",
                    "{\"body\": \"hello\"}", Scope.PROJECT_WRITE),
            e("PUT", "/api/channels/{channelId}/read", "/api/channels/c-web-general/read", null, Scope.READ_MARK),
            e("GET", "/api/tasks/{taskId}/messages", "/api/tasks/t-142/messages", null, Scope.PROJECT_READ),
            e("POST", "/api/tasks/{taskId}/messages", "/api/tasks/t-142/messages", "{\"body\": \"hello\"}",
                    Scope.PROJECT_WRITE),
            e("PUT", "/api/tasks/{taskId}/read", "/api/tasks/t-142/read", null, Scope.READ_MARK),
            e("GET", "/api/projects/{projectId}/git-links", "/api/projects/p-web/git-links", null, Scope.PROJECT_READ),
            e("GET", "/api/tasks/{taskId}/git-links", "/api/tasks/t-142/git-links", null, Scope.PROJECT_READ),
            e("GET", "/api/tasks/{taskId}/handoff", "/api/tasks/t-142/handoff", null, Scope.PROJECT_READ),
            e("PUT", "/api/tasks/{taskId}/handoff", "/api/tasks/t-142/handoff",
                    "{\"whatChanged\": \"The table\", \"howToTest\": \"Open Invoices\"}", Scope.PROJECT_WRITE),
            e("GET", "/api/projects/{projectId}/handoffs", "/api/projects/p-web/handoffs", null, Scope.PROJECT_READ),
            e("GET", "/api/notifications", "/api/notifications", null, Scope.PERSONAL),
            e("PATCH", "/api/notifications", "/api/notifications", "{\"ids\": [], \"read\": true}", Scope.PERSONAL),
            e("GET", "/api/projects", "/api/projects", null, Scope.PERSONAL),
            e("GET", "/api/projects/permissions", "/api/projects/permissions", null, Scope.PERSONAL),
            e("GET", "/api/projects/stats", "/api/projects/stats", null, Scope.PERSONAL),
            e("POST", "/api/projects", "/api/projects", "{\"name\": \"Side project\", \"key\": \"SIDE\"}",
                    Scope.MANAGERS),
            e("PATCH", "/api/projects/{projectId}", "/api/projects/p-web", "{\"name\": \"Taken over\"}",
                    Scope.PROJECT_WRITE),
            e("PUT", "/api/projects/{projectId}/members", "/api/projects/p-web/members",
                    "{\"members\": [{\"userId\": \"u-7\", \"projectRole\": \"project_manager\"}]}", Scope.PROJECT_WRITE),
            e("GET", "/api/projects/{projectId}/members", "/api/projects/p-web/members", null, Scope.PROJECT_READ),
            e("GET", "/api/projects/{projectId}/test-cases", "/api/projects/p-web/test-cases", null,
                    Scope.PROJECT_READ),
            e("POST", "/api/projects/{projectId}/test-cases", "/api/projects/p-web/test-cases",
                    "{\"title\": \"Sneaky test\"}", Scope.PROJECT_WRITE),
            e("PATCH", "/api/test-cases/{testCaseId}", "/api/test-cases/tc-301", "{\"title\": \"Changed\"}",
                    Scope.PROJECT_WRITE),
            e("GET", "/api/projects/{projectId}/test-results", "/api/projects/p-web/test-results", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/projects/{projectId}/qa/summary", "/api/projects/p-web/qa/summary", null,
                    Scope.PROJECT_READ),
            e("POST", "/api/test-cases/{testCaseId}/results", "/api/test-cases/tc-301/results",
                    "{\"status\": \"passed\"}", Scope.PROJECT_WRITE),
            e("GET", "/api/tasks/{taskId}/test-results", "/api/tasks/t-127/test-results", null, Scope.PROJECT_READ),
            e("GET", "/api/evidence/{evidenceId}/content", "/api/evidence/ev-1/content", null, Scope.PROJECT_READ),
            e("GET", "/api/projects/{projectId}/releases", "/api/projects/p-web/releases", null, Scope.PROJECT_READ),
            e("POST", "/api/projects/{projectId}/releases", "/api/projects/p-web/releases",
                    "{\"version\": \"9.9.9\", \"name\": \"Sneaky\"}", Scope.PROJECT_WRITE),
            e("PATCH", "/api/releases/{releaseId}", "/api/releases/rel-web-2-13", "{\"name\": \"Changed\"}",
                    Scope.PROJECT_WRITE),
            e("GET", "/api/projects/{projectId}/deployments", "/api/projects/p-web/deployments", null,
                    Scope.PROJECT_READ),
            e("POST", "/api/releases/{releaseId}/deployments", "/api/releases/rel-web-2-13/deployments",
                    "{\"environment\": \"staging\"}", Scope.PROJECT_WRITE),
            e("GET", "/api/projects/{projectId}/meetings", "/api/projects/p-web/meetings", null, Scope.PROJECT_READ),
            e("POST", "/api/projects/{projectId}/meetings", "/api/projects/p-web/meetings",
                    "{\"title\": \"Sneaky meeting\", \"startsAt\": \"2030-01-07T09:00:00Z\", \"timeZone\": \"UTC\","
                            + " \"durationMinutes\": 30, \"repeat\": \"none\", \"allMembers\": true}",
                    Scope.PROJECT_WRITE),
            e("GET", "/api/meetings/upcoming", "/api/meetings/upcoming", null, Scope.PERSONAL),
            e("GET", "/api/meetings/{meetingId}", "/api/meetings/mtg-web-standup", null, Scope.PROJECT_READ),
            e("PATCH", "/api/meetings/{meetingId}", "/api/meetings/mtg-web-standup", "{\"title\": \"Changed\"}",
                    Scope.PROJECT_WRITE),
            e("POST", "/api/meetings/{meetingId}/cancel", "/api/meetings/mtg-web-standup/cancel", null,
                    Scope.PROJECT_WRITE),
            e("GET", "/api/meetings/{meetingId}/work-items", "/api/meetings/mtg-web-standup/work-items", null,
                    Scope.PROJECT_READ),
            e("POST", "/api/meetings/{meetingId}/work-items", "/api/meetings/mtg-web-standup/work-items",
                    "{\"taskIds\": [\"t-142\"]}", Scope.PROJECT_WRITE),
            e("DELETE", "/api/meetings/{meetingId}/work-items/{taskId}",
                    "/api/meetings/mtg-web-standup/work-items/t-142", null, Scope.PROJECT_WRITE),
            e("GET", "/api/tasks/{taskId}/meetings", "/api/tasks/t-142/meetings", null, Scope.PROJECT_READ),
            // Developer & QA meeting workflows (the meetings' types are set in typedMeetings()).
            e("GET", "/api/projects/{projectId}/sprints", "/api/projects/p-web/sprints", null, Scope.PROJECT_READ),
            e("GET", "/api/meetings/{meetingId}/standup", "/api/meetings/mtg-web-standup/standup", null,
                    Scope.PROJECT_READ),
            e("PUT", "/api/meetings/{meetingId}/standup/{date}/mine",
                    "/api/meetings/mtg-web-standup/standup/2026-12-04/mine", "{\"today\": \"Sneaky update\"}",
                    Scope.PROJECT_WRITE),
            e("POST", "/api/meetings/{meetingId}/standup/{date}/blockers",
                    "/api/meetings/mtg-web-standup/standup/2026-12-04/blockers", "{\"description\": \"Sneaky\"}",
                    Scope.PROJECT_WRITE),
            e("PATCH", "/api/standup-blockers/{blockerId}", "/api/standup-blockers/sb-test",
                    "{\"resolved\": true, \"resolution\": \"Sneaky\"}", Scope.PROJECT_WRITE),
            e("GET", "/api/meetings/{meetingId}/bug-review", "/api/meetings/mtg-web-review/bug-review", null,
                    Scope.PROJECT_READ),
            e("PUT", "/api/meetings/{meetingId}/bug-review/{taskId}/decision",
                    "/api/meetings/mtg-web-review/bug-review/t-147/decision", "{\"decision\": \"rejected\"}",
                    Scope.PROJECT_WRITE),
            e("POST", "/api/meetings/{meetingId}/bug-review/{taskId}/decision/approve",
                    "/api/meetings/mtg-web-review/bug-review/t-147/decision/approve", null, Scope.PROJECT_WRITE),
            e("POST", "/api/meetings/{meetingId}/bug-review/{taskId}/decision/apply",
                    "/api/meetings/mtg-web-review/bug-review/t-147/decision/apply", null, Scope.PROJECT_WRITE),
            e("GET", "/api/meetings/{meetingId}/sprint-review", "/api/meetings/mtg-web-sprint/sprint-review", null,
                    Scope.PROJECT_READ),
            e("POST", "/api/meetings/{meetingId}/sprint-review/assessments",
                    "/api/meetings/mtg-web-sprint/sprint-review/assessments",
                    "{\"result\": \"ready\", \"justification\": \"Sneaky\"}", Scope.PROJECT_WRITE),
            e("POST", "/api/meetings/{meetingId}/sprint-review/assessments/{assessmentId}/approve",
                    "/api/meetings/mtg-web-sprint/sprint-review/assessments/sra-test/approve", null,
                    Scope.PROJECT_WRITE),
            // Meeting attachments (ma-test, a file on the review prep, is added in typedMeetings()).
            e("GET", "/api/meetings/{meetingId}/attachments", "/api/meetings/mtg-web-review/attachments", null,
                    Scope.PROJECT_READ),
            new Endpoint(HttpMethod.POST, "/api/meetings/{meetingId}/attachments",
                    "/api/meetings/mtg-web-review/attachments", null, Scope.PROJECT_WRITE, true),
            e("POST", "/api/meetings/{meetingId}/attachments/announce",
                    "/api/meetings/mtg-web-review/attachments/announce", "{\"attachmentIds\": [\"ma-test\"]}",
                    Scope.PROJECT_WRITE),
            e("GET", "/api/meeting-attachments/{attachmentId}", "/api/meeting-attachments/ma-test", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/meeting-attachments/{attachmentId}/content", "/api/meeting-attachments/ma-test/content",
                    null, Scope.PROJECT_READ),
            e("DELETE", "/api/meeting-attachments/{attachmentId}", "/api/meeting-attachments/ma-test", null,
                    Scope.PROJECT_WRITE),
            // Minutes of Meeting (mm-test: published minutes of the review prep, with an action item; typedMeetings()).
            e("GET", "/api/meetings/{meetingId}/minutes", "/api/meetings/mtg-web-review/minutes", null, Scope.PROJECT_READ),
            e("GET", "/api/meetings/{meetingId}/history", "/api/meetings/mtg-web-review/history", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/projects/{projectId}/meetings/past", "/api/projects/p-web/meetings/past", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/projects/{projectId}/meeting-templates", "/api/projects/p-web/meeting-templates", null,
                    Scope.PROJECT_READ),
            e("POST", "/api/projects/{projectId}/meeting-templates", "/api/projects/p-web/meeting-templates",
                    "{\"name\": \"Sync\", \"title\": \"Weekly sync\", \"durationMinutes\": 30, \"repeat\": \"none\","
                    + " \"timeZone\": \"UTC\"}", Scope.PROJECT_WRITE),
            e("GET", "/api/meeting-templates/{templateId}", "/api/meeting-templates/mtpl-test", null, Scope.PROJECT_READ),
            e("PUT", "/api/meeting-templates/{templateId}", "/api/meeting-templates/mtpl-test",
                    "{\"name\": \"Sync 2\", \"title\": \"Weekly sync\", \"durationMinutes\": 30, \"repeat\": \"none\","
                    + " \"timeZone\": \"UTC\"}", Scope.PROJECT_WRITE),
            e("DELETE", "/api/meeting-templates/{templateId}", "/api/meeting-templates/mtpl-test", null,
                    Scope.PROJECT_WRITE),
            e("GET", "/api/meetings/{meetingId}/minutes/{date}", "/api/meetings/mtg-web-review/minutes/2026-11-26", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/meetings/{meetingId}/minutes/{date}/template",
                    "/api/meetings/mtg-web-review/minutes/2026-11-26/template", null, Scope.PROJECT_WRITE),
            e("POST", "/api/meetings/{meetingId}/minutes/{date}", "/api/meetings/mtg-web-review/minutes/2026-11-19",
                    "{\"content\": {\"title\": \"Sneaky\"}}", Scope.PROJECT_WRITE),
            new Endpoint(HttpMethod.POST, "/api/meetings/{meetingId}/minutes/{date}/documents",
                    "/api/meetings/mtg-web-review/minutes/2026-11-26/documents", null, Scope.PROJECT_WRITE, true),
            e("PUT", "/api/meeting-minutes/{minutesId}/draft", "/api/meeting-minutes/mm-test/draft",
                    "{\"content\": {\"title\": \"Sneaky\"}}", Scope.PROJECT_WRITE),
            e("POST", "/api/meeting-minutes/{minutesId}/publish", "/api/meeting-minutes/mm-test/publish", null,
                    Scope.PROJECT_WRITE),
            e("POST", "/api/meeting-minutes/{minutesId}/revise", "/api/meeting-minutes/mm-test/revise", null,
                    Scope.PROJECT_WRITE),
            e("DELETE", "/api/meeting-minutes/{minutesId}/draft", "/api/meeting-minutes/mm-test/draft", null,
                    Scope.PROJECT_WRITE),
            e("POST", "/api/meeting-minutes/{minutesId}/archive", "/api/meeting-minutes/mm-test/archive", null,
                    Scope.PROJECT_WRITE),
            e("GET", "/api/meeting-minutes/{minutesId}/revisions/{revision}", "/api/meeting-minutes/mm-test/revisions/1",
                    null, Scope.PROJECT_READ),
            e("PATCH", "/api/meeting-minutes/{minutesId}/action-items/{itemId}",
                    "/api/meeting-minutes/mm-test/action-items/ai-00000000-0000-0000-0000-000000000001",
                    "{\"status\": \"done\"}", Scope.PROJECT_WRITE),
            e("GET", "/api/meeting-minutes/{minutesId}/export", "/api/meeting-minutes/mm-test/export", null,
                    Scope.PROJECT_READ),
            // Decision Log (dec-test: a decision of Customer Portal, added in typedMeetings()).
            e("GET", "/api/projects/{projectId}/decisions", "/api/projects/p-web/decisions", null, Scope.PROJECT_READ),
            e("POST", "/api/projects/{projectId}/decisions", "/api/projects/p-web/decisions",
                    "{\"title\": \"Sneaky\", \"decidedOn\": \"2026-11-26\"}", Scope.PROJECT_WRITE),
            e("GET", "/api/decisions/{decisionId}", "/api/decisions/dec-test", null, Scope.PROJECT_READ),
            e("PUT", "/api/decisions/{decisionId}", "/api/decisions/dec-test",
                    "{\"title\": \"Sneaky\", \"decidedOn\": \"2026-11-26\"}", Scope.PROJECT_WRITE),
            e("POST", "/api/decisions/{decisionId}/status", "/api/decisions/dec-test/status",
                    "{\"status\": \"reversed\", \"reason\": \"Sneaky\"}", Scope.PROJECT_WRITE),
            e("POST", "/api/projects/{projectId}/calls", "/api/projects/p-web/calls", null, Scope.PROJECT_CALL),
            e("GET", "/api/projects/{projectId}/calls/latest", "/api/projects/p-web/calls/latest", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/search", "/api/search?q=invoice", null, Scope.PERSONAL),
            e("GET", "/api/projects/{projectId}/sprints/current", "/api/projects/p-web/sprints/current", null,
                    Scope.PROJECT_READ),
            e("GET", "/api/projects/{projectId}/tasks", "/api/projects/p-web/tasks", null, Scope.PROJECT_READ),
            e("GET", "/api/tasks", "/api/tasks?assigneeId=u-1", null, Scope.PERSONAL),
            e("GET", "/api/tasks/{taskId}", "/api/tasks/t-142", null, Scope.PROJECT_READ),
            e("POST", "/api/projects/{projectId}/tasks", "/api/projects/p-web/tasks",
                    "{\"title\": \"Sneaky task\", \"type\": \"task\", \"status\": \"todo\", \"priority\": \"low\"}",
                    Scope.PROJECT_WRITE),
            e("PATCH", "/api/tasks/{taskId}", "/api/tasks/t-142", "{\"title\": \"Changed by someone\"}",
                    Scope.PROJECT_WRITE),
            e("GET", "/api/admin/users", "/api/admin/users", null, Scope.ADMIN),
            e("POST", "/api/admin/users", "/api/admin/users",
                    "{\"name\": \"New Admin\", \"email\": \"new.admin@devflow.example\", \"role\": \"admin\","
                            + " \"password\": \"Another-pass-2026\"}", Scope.ADMIN),
            e("PATCH", "/api/admin/users/{userId}", "/api/admin/users/u-1", "{\"role\": \"admin\"}", Scope.ADMIN),
            e("PUT", "/api/admin/users/{userId}/password", "/api/admin/users/u-5/password",
                    "{\"password\": \"Another-pass-2026\"}", Scope.ADMIN),
            e("DELETE", "/api/admin/users/{userId}", "/api/admin/users/u-7", null, Scope.ADMIN),
            e("POST", "/api/admin/users/{userId}/restore", "/api/admin/users/u-7/restore", null, Scope.ADMIN),
            e("GET", "/api/me", "/api/me", null, Scope.PERSONAL),
            e("PATCH", "/api/me", "/api/me", "{\"title\": \"Engineer\"}", Scope.PERSONAL),
            e("GET", "/api/me/preferences", "/api/me/preferences", null, Scope.PERSONAL),
            e("PATCH", "/api/me/preferences", "/api/me/preferences", "{\"mentions\": false}", Scope.PERSONAL),
            e("GET", "/api/workspace", "/api/workspace", null, Scope.PERSONAL),
            e("GET", "/api/admin/settings", "/api/admin/settings", null, Scope.ADMIN),
            e("PATCH", "/api/admin/settings", "/api/admin/settings", "{\"workspaceName\": \"Taken over\"}",
                    Scope.ADMIN),
            e("GET", "/api/users", "/api/users", null, Scope.PERSONAL),
            // Read by admins and by whoever manages some project's members (PermissionMatrixIT checks who).
            e("GET", "/api/admin/permissions", "/api/admin/permissions", null, Scope.PERSONAL),
            e("PUT", "/api/admin/permissions", "/api/admin/permissions",
                    "{\"workspace\": {}, \"inProjects\": {}, \"projectRoles\": {}}", Scope.ADMIN));

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    /**
     * The demo meetings are all plain meetings: here the standup, the review prep and a new one become a
     * Daily Standup, a Bug Review (with WEB-147 under review and a proposed decision) and a Sprint Review
     * (with an assessment), each with a blocker or record to change, so their endpoints answer for real.
     * The review prep also gets an attached file (ma-test), for the attachment endpoints.
     */
    @BeforeEach
    void typedMeetings() {
        jdbc.update("update meetings set meeting_type = 'standup' where id = 'mtg-web-standup'");
        jdbc.update("update meetings set meeting_type = 'bug_review' where id = 'mtg-web-review'");
        jdbc.update("insert into meetings (id, project_id, title, agenda, starts_at, time_zone, duration_minutes,"
                + " repeat_rule, all_members, created_by, created_at, updated_at, meeting_type, sprint_id) values"
                + " ('mtg-web-sprint', 'p-web', 'Sprint 14 review', '', '2026-11-06 08:00:00', 'UTC', 60, 'none', true,"
                + " 'u-4', utc_timestamp(3), utc_timestamp(3), 'sprint_review', 's-web-14')");
        jdbc.update("insert into standup_blockers (id, meeting_id, occurrence_date, reported_by, description, created_at,"
                + " updated_at) values ('sb-test', 'mtg-web-standup', '2026-12-03', 'u-1', 'Waiting on the API',"
                + " utc_timestamp(3), utc_timestamp(3))");
        jdbc.update("insert into meeting_work_items (meeting_id, task_id, linked_by, linked_at) values"
                + " ('mtg-web-review', 't-147', 'u-4', utc_timestamp(3))");
        jdbc.update("insert into bug_review_decisions (id, meeting_id, task_id, decision, status, proposed_by,"
                + " proposed_at, updated_at) values ('brd-test', 'mtg-web-review', 't-147', 'confirmed', 'proposed',"
                + " 'u-4', utc_timestamp(3), utc_timestamp(3))");
        jdbc.update("insert into sprint_review_assessments (id, meeting_id, sprint_id, result, justification,"
                + " assessed_by, assessed_at) values ('sra-test', 'mtg-web-sprint', 's-web-14', 'not_ready',"
                + " 'Two blockers left', 'u-4', utc_timestamp(3))");
        jdbc.update("insert into meeting_attachments (id, meeting_id, name, content_type, size, content_sha256,"
                + " uploaded_by_id, created_at) values ('ma-test', 'mtg-web-review', 'notes.txt', 'text/plain', 5,"
                + " 'test-hash', 'u-4', utc_timestamp(3))");
        jdbc.update("insert into meeting_attachment_files (attachment_id, content) values ('ma-test', 'notes')");
        String minutes = "{\"title\": \"Sprint review prep\", \"date\": \"2026-11-26\", \"timeZone\": \"Europe/Berlin\","
                + " \"meetingType\": \"bug_review\", \"attendeeIds\": [], \"agenda\": [], \"discussion\": [],"
                + " \"observations\": [], \"decisions\": [], \"actionItems\": [{\"id\": \"ai-00000000-0000-0000-0000-000000000001\","
                + " \"title\": \"Retest\", \"ownerId\": \"u-3\", \"priority\": \"high\", \"status\": \"open\"}]}";
        jdbc.update("insert into meeting_minutes (id, meeting_id, occurrence_date, status, revision, draft, created_by,"
                + " created_at, updated_by, updated_at, published_by, published_at) values ('mm-test', 'mtg-web-review',"
                + " '2026-11-26', 'published', 1, null, 'u-4', utc_timestamp(3), 'u-4', utc_timestamp(3), 'u-4',"
                + " utc_timestamp(3))");
        jdbc.update("insert into meeting_minutes_revisions (minutes_id, revision, content, published_by, published_at)"
                + " values ('mm-test', 1, ?, 'u-4', utc_timestamp(3))", minutes);
        jdbc.update("insert into meeting_minutes_action_items (id, minutes_id, position, title, owner_id, status)"
                + " values ('ai-00000000-0000-0000-0000-000000000001', 'mm-test', 0, 'Retest', 'u-3', 'open')");
        jdbc.update("insert into project_decisions (id, project_id, number, title, decided_on, decider_ids, source,"
                + " recorded_by, recorded_at, updated_by, updated_at) values ('dec-test', 'p-web', 1,"
                + " 'Ship 2.14 on Monday', '2026-11-26', '[]', 'manual', 'u-4', utc_timestamp(3), 'u-4', utc_timestamp(3))");
        jdbc.update("insert into meeting_templates (id, project_id, name, meeting_type, title, agenda_items,"
                + " duration_minutes, repeat_rule, time_zone, all_members, attendee_ids, created_by, created_at,"
                + " updated_by, updated_at) values ('mtpl-test', 'p-web', 'Weekly', 'general', 'Weekly sync', '[]', 30,"
                + " 'none', 'UTC', true, '[]', 'u-4', utc_timestamp(3), 'u-4', utc_timestamp(3))");
    }

    private int perform(Endpoint endpoint) throws Exception {
        MvcResult result = mvc.perform(endpoint.build().with(signedIn()).with(csrf())).andReturn();
        return result.getResponse().getStatus();
    }

    @Test
    void everyEndpointIsCheckedHere() {
        Set<String> mapped = new TreeSet<>();
        handlerMapping.getHandlerMethods().keySet().forEach(info -> info.getPathPatternsCondition().getPatternValues()
                .stream().filter(pattern -> pattern.startsWith("/api/"))
                .forEach(pattern -> info.getMethodsCondition().getMethods()
                        .forEach(method -> mapped.add(method.name() + " " + pattern))));
        Set<String> listed = new TreeSet<>(PUBLIC);
        PROTECTED.forEach(endpoint -> listed.add(endpoint.key()));
        assertThat(mapped).as("add new endpoints to EndpointSecurityIT, with who they are for")
                .containsExactlyInAnyOrderElementsOf(listed);
    }

    @Test
    void withoutASessionEveryProtectedEndpointAnswers401() throws Exception {
        actAs(null);
        for (Endpoint endpoint : PROTECTED) {
            mvc.perform(endpoint.build().with(csrf()))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.detail").value("Sign in to continue."));
        }
    }

    @Test
    void aDeactivatedAccountsSessionStopsAtOnce() throws Exception {
        getJson("/api/projects").andExpect(status().isOk());
        jdbc.update("update users set active = false, deactivated_at = utc_timestamp(3) where id = 'u-1'");
        getJson("/api/projects").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Sign in to continue."));
    }

    @Test
    void someoneOnNoProjectGetsNothingOfOneFromAnyEndpoint() throws Exception {
        String hash = jdbc.queryForObject("select password_hash from users where id = ?", String.class, MEMBER);
        jdbc.update("update users set active = true, deactivated_at = null, password_hash = ?, password_changed_at = null"
                + " where id = ?", hash, OUTSIDER);
        actAs(OUTSIDER);
        List<String> leaks = new ArrayList<>();
        for (Endpoint endpoint : PROTECTED) {
            if (endpoint.scope() == Scope.PROJECT_READ || endpoint.scope() == Scope.PROJECT_WRITE
                    || endpoint.scope() == Scope.READ_MARK || endpoint.scope() == Scope.PROJECT_CALL) {
                int status = perform(endpoint);
                if (status != 403 && status != 404) {
                    leaks.add(endpoint.key() + " -> " + status);
                }
            }
        }
        assertThat(leaks).as("project endpoints that answered someone outside the project").isEmpty();

        // The lists that are open to everyone hold nothing of it either.
        getJson("/api/projects").andExpect(jsonPath("$").isEmpty());
        getJson("/api/projects/permissions").andExpect(jsonPath("$").isEmpty());
        getJson("/api/projects/stats").andExpect(jsonPath("$").isEmpty());
        getJson("/api/bugs?projectId=all").andExpect(jsonPath("$.items").isEmpty());
        getJson("/api/tasks?assigneeId=u-1").andExpect(jsonPath("$").isEmpty());
        getJson("/api/search?q=invoice").andExpect(jsonPath("$.total").value(0));
        getJson("/api/notifications").andExpect(jsonPath("$[*].projectId", not(hasItem("p-web"))));
    }

    @Test
    void aViewerChangesNothingInTheirProject() throws Exception {
        actAs(VIEWER); // Hana: viewer, on Customer Portal
        List<String> allowed = new ArrayList<>();
        for (Endpoint endpoint : PROTECTED) {
            if (endpoint.scope() == Scope.PROJECT_WRITE || endpoint.scope() == Scope.MANAGERS
                    || endpoint.scope() == Scope.ADMIN) {
                int status = perform(endpoint);
                if (status != 403 && status != 404) {
                    allowed.add(endpoint.key() + " -> " + status);
                }
            }
        }
        assertThat(allowed).as("changes a viewer could make").isEmpty();
        // Marking things read is theirs to do, and so is starting a call (by default).
        putEmpty("/api/channels/c-web-general/read").andExpect(status().is2xxSuccessful());
        postEmpty("/api/projects/p-web/calls").andExpect(status().isCreated());
    }

    @Test
    void membersCantDoWhatOnlyManagersAndAdminsDo() throws Exception {
        for (String userId : new String[] {MEMBER, MANAGER}) {
            actAs(userId);
            for (Endpoint endpoint : PROTECTED) {
                boolean refused = endpoint.scope() == Scope.ADMIN
                        || (endpoint.scope() == Scope.MANAGERS && userId.equals(MEMBER));
                if (refused) {
                    assertThat(perform(endpoint)).as(userId + " " + endpoint.key()).isEqualTo(403);
                }
            }
        }
        assertThat(count("select count(*) from users where email = 'new.admin@devflow.example'")).isZero();
        assertThat(count("select count(*) from users where id = 'u-1' and role = 'member'")).isEqualTo(1);
    }

    @Test
    void idsAndRolesInARequestBodyAreNotTrusted() throws Exception {
        // Moving a task to another project, or rewriting who reported it: ignored.
        patchJson("/api/tasks/t-142", """
                {"projectId": "p-fld", "reporterId": "u-5", "key": "FLD-1", "title": "Still in WEB"}""")
                .andExpect(status().isOk());
        assertThat(count("select count(*) from tasks where id = 't-142' and project_id = 'p-web'"
                + " and task_key = 'WEB-142' and title = 'Still in WEB'")).isEqualTo(1);

        // Raising your own role: refused for a manager, and an admin is already at the top.
        actAs(MANAGER);
        patchJson("/api/admin/users/u-4", "{\"role\": \"admin\"}").andExpect(status().isForbidden());
        assertThat(count("select count(*) from users where id = 'u-4' and role = 'manager'")).isEqualTo(1);

        // A role or permission the API doesn't know is refused, not stored.
        actAs(ADMIN);
        patchJson("/api/admin/users/u-1", "{\"role\": \"owner\"}").andExpect(status().isBadRequest());
    }

    @Test
    void theLastActiveAdminStays() throws Exception {
        actAs(ADMIN); // Daniel is the only admin in the demo
        patchJson("/api/admin/users/u-5", "{\"role\": \"manager\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.role")
                        .value("Keep at least one active admin, so someone can manage the workspace."));
        patchJson("/api/admin/users/u-5", "{\"active\": false}").andExpect(status().isBadRequest());
        deleteRequest("/api/admin/users/u-5").andExpect(status().isConflict()); // your own account
        assertThat(count("select count(*) from users where role = 'admin' and active = true")).isEqualTo(1);

        // With a second admin, one of them may step down.
        patchJson("/api/admin/users/u-4", "{\"role\": \"admin\"}").andExpect(status().isOk());
        patchJson("/api/admin/users/u-5", "{\"role\": \"manager\"}").andExpect(status().isOk());
        assertThat(count("select count(*) from audit_log where action = 'account.role_changed' and actor_id = 'u-5'"))
                .isGreaterThanOrEqualTo(2);
    }

    @Test
    void onlyAdminsRemoveAccountsAndOnlyAfterTheWait() throws Exception {
        actAs(MANAGER);
        deleteRequest("/api/admin/users/u-8").andExpect(status().isForbidden());
        actAs(ADMIN);
        // Mia was deactivated 12 days ago: too soon. Leo, 45 days ago: removable.
        deleteRequest("/api/admin/users/u-8").andExpect(status().isConflict());
        deleteRequest("/api/admin/users/u-7").andExpect(status().isOk());
        deleteRequest("/api/admin/users/u-1").andExpect(status().isConflict()); // still active
        assertThat(count("select count(*) from audit_log where action = 'account.removed' and target_id = 'u-7'"))
                .isEqualTo(1);
    }

    @Test
    void otherPeoplesEmailsAreForAdminsOnly() throws Exception {
        getJson("/api/users")
                .andExpect(jsonPath("$[?(@.id == 'u-1')].email", hasItem("alex.rivera@devflow.example")))
                .andExpect(jsonPath("$[?(@.id != 'u-1')].email", everyItem(nullValue())));
        getJson("/api/projects/p-web/members")
                .andExpect(jsonPath("$[?(@.id != 'u-1')].email", everyItem(nullValue())));
        getJson("/api/me").andExpect(jsonPath("$.email").value("alex.rivera@devflow.example"));

        actAs(ADMIN);
        getJson("/api/users").andExpect(jsonPath("$[?(@.id == 'u-1')].email", hasItem("alex.rivera@devflow.example")));
    }

    @Test
    void privateChannelMembershipChangesAreAudited() throws Exception {
        actAs(MANAGER); // Sofia, in #leads
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-5\", \"u-2\"]}")
                .andExpect(status().isOk());
        postJson("/api/projects/p-web/channels",
                "{\"name\": \"hiring\", \"description\": \"\", \"isPrivate\": true, \"memberIds\": [\"u-5\"]}")
                .andExpect(status().isCreated());
        actAs(ADMIN);
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-2\"]}").andExpect(status().isOk());

        getJson("/api/admin/audit-log")
                .andExpect(jsonPath("$.items[*].summary", hasItem(
                        "Private channel #leads in Customer Portal: added Priya Natarajan")))
                .andExpect(jsonPath("$.items[*].summary", hasItem(
                        "Created private channel #hiring in Customer Portal for Sofia Alvarez, Daniel Okafor")))
                .andExpect(jsonPath("$.items[*].summary", hasItem(
                        "Private channel #leads in Customer Portal: Daniel Okafor left")));
    }
}
