package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Meeting attachments. Members may schedule meetings by default (meetings.manage), so tests that need
 * someone who only takes part take it away from Marcus. Demo data: Customer Portal (p-web) has "Sprint review prep" (mtg-web-review,
 * organized by Sofia, u-4, a manager; inviting Sofia, Alex, u-1, and u-2) and "Daily standup"
 * (mtg-web-standup, everyone on the project). Marcus (u-3) is a member who isn't invited to the review
 * prep; Hana (u-6) is a viewer; Daniel (u-5) is an admin. Payments API (p-pay) has "Payments weekly
 * sync" (mtg-pay-sync), which Hana can't see.
 */
@RecordApplicationEvents
class MeetingAttachmentsIT extends ApiIntegrationTest {

    private static final String REVIEW = "/api/meetings/mtg-web-review/attachments";
    private static final String STANDUP = "/api/meetings/mtg-web-standup/attachments";
    private static final String MARCUS = "u-3";
    /** What a viewer is told about any change (AccessPolicy). */
    private static final String VIEWER_MESSAGE = "Your workspace role can see your projects but not make changes.";

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2, 3};
    private static final byte[] PDF = "%PDF-1.7\n1 0 obj\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] XLSX = MeetingAttachmentRulesTest.officeFile("xlsx");

    @Autowired
    private ApplicationEvents events;

    private static MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("files", name, "application/octet-stream", content);
    }

    private static MockMultipartFile text(String name, String content) {
        return file(name, content.getBytes(StandardCharsets.UTF_8));
    }

    private ResultActions upload(String url, MockMultipartFile... files) throws Exception {
        var request = multipart(url).with(signedIn()).with(csrf());
        for (MockMultipartFile file : files) {
            request.file(file);
        }
        return mvc.perform(request);
    }

    private String idOf(String name) {
        return jdbc.queryForObject("select id from meeting_attachments where name = ?", String.class, name);
    }

    private List<String> liveEventTypes() {
        return events.stream(Record.class).map(String::valueOf).filter(text -> text.startsWith("LiveEvent[type="))
                .map(text -> text.substring("LiveEvent[type=".length(), text.indexOf(','))).toList();
    }

    /** Marcus without meetings.manage (members have it by default), keeping meetings.participate. */
    private void restrictMarcus() {
        jdbc.update("update project_members set restrictions = 'meetings.manage' where project_id = 'p-web'"
                + " and user_id = 'u-3'");
    }

    private int files(String meetingId) {
        return count("select count(*) from meeting_attachments where meeting_id = ?", meetingId);
    }

    @Test
    void someoneInvitedAttachesFilesAndEveryoneWhoSeesTheMeetingListsThem() throws Exception {
        // Alex (a member, invited) attaches a screenshot, a spec and a report.
        upload(REVIEW, file("checkout.png", PNG), file("spec.pdf", PDF), file("Sprint report.xlsx", XLSX))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.meetingId").value("mtg-web-review"))
                .andExpect(jsonPath("$.canUpload").value(true))
                .andExpect(jsonPath("$.maxPerMeeting").value(20))
                .andExpect(jsonPath("$.maxPerUpload").value(6))
                .andExpect(jsonPath("$.maxFileMb").value(10))
                // Newest first: the files keep the order they were chosen in, a millisecond apart.
                .andExpect(jsonPath("$.attachments[*].name", contains("Sprint report.xlsx", "spec.pdf", "checkout.png")))
                .andExpect(jsonPath("$.attachments[*].extension", contains("xlsx", "pdf", "png")))
                .andExpect(jsonPath("$.attachments[*].preview", contains(nullValue(), is("pdf"), is("image"))))
                .andExpect(jsonPath("$.attachments[2].contentType").value("image/png"))
                .andExpect(jsonPath("$.attachments[0].contentType")
                        .value("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(jsonPath("$.attachments[2].size").value(PNG.length))
                .andExpect(jsonPath("$.attachments[*].uploadedById", everyItem(is(MEMBER))))
                .andExpect(jsonPath("$.attachments[*].canDelete", everyItem(is(true))))
                .andExpect(jsonPath("$.attachments[0].createdAt").exists())
                .andExpect(jsonPath("$.attachments[0].url", containsString("/api/meeting-attachments/")))
                .andExpect(jsonPath("$.attachments[0].downloadUrl", containsString("/content?download=true")));
        assertThat(files("mtg-web-review")).isEqualTo(3);
        assertThat(count("select count(*) from meeting_attachment_files f join meeting_attachments a"
                + " on a.id = f.attachment_id where a.meeting_id = 'mtg-web-review'")).isEqualTo(3);

        // One activity entry for the upload.
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("attached 3 files to"))
                .andExpect(jsonPath("$[0].target").value("Sprint review prep"))
                .andExpect(jsonPath("$[0].detail").value("checkout.png, spec.pdf, Sprint report.xlsx"));

        // Everyone invited (and the organizer) is told once; not Alex, nor Marcus (not invited).
        List<Map<String, Object>> told = jdbc.queryForList("select user_id, message, target, excerpt from notifications"
                + " where type = 'meeting_file' order by user_id");
        assertThat(told).extracting(row -> row.get("user_id")).containsExactly("u-2", "u-4");
        assertThat(told.get(0)).containsEntry("message", "attached 3 files to")
                .containsEntry("target", "Sprint review prep")
                .containsEntry("excerpt", "checkout.png, spec.pdf, Sprint report.xlsx");

        // Live: only the meeting's id goes out.
        assertThat(liveEventTypes()).contains("meeting.attachments");
        assertThat(events.stream(Record.class).map(String::valueOf)
                .filter(text -> text.startsWith("LiveEvent[type=meeting.attachments")))
                .allMatch(text -> text.contains("data={meetingId=mtg-web-review}"));

        // Hana (a viewer) sees them, and may neither attach nor remove.
        actAs(VIEWER);
        getJson(REVIEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments", hasSize(3)))
                .andExpect(jsonPath("$.canUpload").value(false))
                .andExpect(jsonPath("$.attachments[*].canDelete", everyItem(is(false))));
        getJson("/api/meeting-attachments/" + idOf("spec.pdf")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("spec.pdf"))
                .andExpect(jsonPath("$.meetingId").value("mtg-web-review"));
    }

    @Test
    void filesAreServedSoTheyCantRunAsAPageOfThisSite() throws Exception {
        upload(REVIEW, file("checkout.png", PNG), file("spec.pdf", PDF), file("report.xlsx", XLSX),
                text("notes.csv", "a,b\n1,2")).andExpect(status().isCreated());

        // An image: shown, with no scripts and no type guessing.
        mvc.perform(get("/api/meeting-attachments/" + idOf("checkout.png") + "/content").with(signedIn()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Content-Disposition", startsWith("inline")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", containsString("sandbox")))
                .andExpect(content().bytes(PNG));
        // Download: saved, not shown.
        mvc.perform(get("/api/meeting-attachments/" + idOf("checkout.png") + "/content?download=true")
                        .with(signedIn()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", startsWith("attachment")))
                .andExpect(header().string("Content-Disposition", containsString("checkout.png")))
                .andExpect(header().string("Content-Security-Policy", containsString("sandbox")));
        // A PDF opens in the browser's own viewer.
        mvc.perform(get("/api/meeting-attachments/" + idOf("spec.pdf") + "/content").with(signedIn()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", startsWith("inline")));
        // Office files and CSV are always saved, never shown.
        for (String name : List.of("report.xlsx", "notes.csv")) {
            mvc.perform(get("/api/meeting-attachments/" + idOf(name) + "/content").with(signedIn()))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Disposition", startsWith("attachment")))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        }
    }

    @Test
    void onlyRealFilesOfTheAcceptedKindsAreAttached() throws Exception {
        String typeError = " can’t be attached. Use an image, video, PDF, text file, or a Word, Excel or PowerPoint file.";
        upload(REVIEW, text("run.exe", "MZ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("run.exe" + typeError));
        upload(REVIEW, text("logo.svg", "<svg onload=alert(1)>")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("logo.svg" + typeError));
        upload(REVIEW, file("budget.xlsm", XLSX)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("budget.xlsm" + typeError));
        // A macro-enabled file renamed to .docx, or any other ZIP, isn't an Office file.
        upload(REVIEW, file("letter.docx", MeetingAttachmentRulesTest.officeFile("docm"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("letter.docx isn’t a real .docx file. Attach the original file."));
        upload(REVIEW, file("plan.docx", MeetingAttachmentRulesTest.plainZip())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("plan.docx isn’t a real .docx file. Attach the original file."));
        // Renamed files: the bytes must be what the name says (the browser's own type is ignored).
        upload(REVIEW, new MockMultipartFile("files", "page.png", "image/png",
                        "<html><script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("page.png isn’t a real .png file. Attach the original file."));
        upload(REVIEW, file("tool.pdf", new byte[] {'M', 'Z', 0, 0})).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("tool.pdf isn’t a real .pdf file. Attach the original file."));
        upload(REVIEW, file("dump.log", new byte[] {'o', 'k', 0, 1})).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("dump.log isn’t a real .log file. Attach the original file."));
        upload(REVIEW, file("empty.txt", new byte[0])).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("empty.txt is empty."));
        upload(REVIEW, file(".png", PNG)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("Give the file a name before attaching it."));
        byte[] big = new byte[10 * 1024 * 1024 + 1];
        System.arraycopy(PDF, 0, big, 0, PDF.length);
        upload(REVIEW, file("huge.pdf", big)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("huge.pdf is over 10 MB. Files can be up to 10 MB."));
        upload(REVIEW, file("x".repeat(252) + ".png", PNG)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("Rename the file to under 255 characters before attaching it."));
        mvc.perform(multipart(REVIEW).with(signedIn()).with(csrf())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.files").value("Choose a file to attach."));
        MockMultipartFile[] seven = new MockMultipartFile[7];
        Arrays.setAll(seven, i -> text("n" + i + ".txt", "note " + i));
        upload(REVIEW, seven).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.files").value("Attach up to 6 files at a time."));
        // All or none: one bad file and nothing is kept.
        upload(REVIEW, file("good.png", PNG), text("bad.exe", "MZ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.1']").exists());
        assertThat(files("mtg-web-review")).isZero();
        assertThat(count("select count(*) from meeting_attachment_files")).isZero();

        // Errors name the part's position as sent, empty parts included.
        upload(REVIEW, new MockMultipartFile("files", "", "application/octet-stream", new byte[0]), file("good.png", PNG),
                text("bad.exe", "MZ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.2']").exists());

        // The name is the file's own: no folder, no line breaks.
        upload(REVIEW, file("C:\\Users\\alex\\shots\\bad\r\nname.png", PNG)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.attachments[0].name").value("badname.png"));
    }

    @Test
    void theSameFileIsntAttachedTwice() throws Exception {
        upload(REVIEW, file("checkout.png", PNG), file("copy of checkout.png", PNG))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.1']").value("copy of checkout.png is in this upload twice."));
        upload(REVIEW, file("checkout.png", PNG)).andExpect(status().isCreated());
        upload(REVIEW, file("renamed.png", PNG)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value("renamed.png is already attached to this meeting."));
        // Another meeting may have the same file.
        upload(STANDUP, file("checkout.png", PNG)).andExpect(status().isCreated());
        assertThat(files("mtg-web-review")).isEqualTo(1);
    }

    @Test
    void aMeetingKeepsUpToTwentyFiles() throws Exception {
        for (int i = 0; i < 19; i++) {
            jdbc.update("insert into meeting_attachments (id, meeting_id, name, content_type, size, content_sha256,"
                    + " uploaded_by_id, created_at) values (?, 'mtg-web-review', ?, 'text/plain', 1, ?, 'u-4',"
                    + " utc_timestamp(3))", "ma-" + i, "n" + i + ".txt", "hash-" + i);
        }
        upload(REVIEW, text("a.txt", "a"), text("b.txt", "b")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.files").value("A meeting can have up to 20 files (this one can take 1 more)."));
        upload(REVIEW, text("a.txt", "a")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.attachments", hasSize(20)));
        upload(REVIEW, text("b.txt", "b")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.files").value("A meeting can have up to 20 files (this one has them all)."));
    }

    @Test
    void whoMayAttachFiles() throws Exception {
        // Members schedule meetings by default (meetings.manage), so they attach to any meeting; Marcus here
        // has that taken away, and isn't invited to the review prep: not there, but to the standup (everyone).
        restrictMarcus();
        actAs(MARCUS);
        upload(REVIEW, file("a.png", PNG)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You aren’t invited to “Sprint review prep”, so you can’t attach files to it."));
        getJson(REVIEW).andExpect(jsonPath("$.canUpload").value(false));
        upload(STANDUP, file("a.png", PNG)).andExpect(status().isCreated());

        // Hana, a viewer: read-only, even where everyone is invited.
        actAs(VIEWER);
        upload(STANDUP, file("b.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 9})).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(VIEWER_MESSAGE));

        // Whoever schedules meetings attaches to any of them; so does the organizer when not invited.
        actAs(ADMIN); // Daniel: not invited to the review prep
        upload(REVIEW, file("c.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 10})).andExpect(status().isCreated());
        jdbc.update("update meetings set created_by = 'u-3' where id = 'mtg-web-review'");
        actAs(MARCUS);
        getJson(REVIEW).andExpect(jsonPath("$.canUpload").value(true));
        upload(REVIEW, file("d.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 11})).andExpect(status().isCreated());
    }

    @Test
    void theUploaderTheOrganizerOrAMeetingsManagerRemovesAFile() throws Exception {
        upload(STANDUP, file("mine.png", PNG), file("spec.pdf", PDF)).andExpect(status().isCreated()); // Alex
        String mine = idOf("mine.png");
        String spec = idOf("spec.pdf");

        // Marcus (a member without meetings.manage, not the uploader nor the organizer) and Hana (a viewer) can't.
        restrictMarcus();
        actAs(MARCUS);
        getJson(STANDUP).andExpect(jsonPath("$.attachments[*].canDelete", everyItem(is(false))));
        deleteRequest("/api/meeting-attachments/" + mine).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only whoever attached mine.png, the meeting’s organizer, or someone who schedules meetings can remove it."));
        actAs(VIEWER);
        deleteRequest("/api/meeting-attachments/" + mine).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(VIEWER_MESSAGE));
        assertThat(files("mtg-web-standup")).isEqualTo(2);

        // The uploader removes theirs: its bytes go with it, and it's in the activity feed.
        actAs(MEMBER);
        deleteRequest("/api/meeting-attachments/" + mine).andExpect(status().isNoContent());
        assertThat(count("select count(*) from meeting_attachment_files where attachment_id = ?", mine)).isZero();
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("removed a file from"))
                .andExpect(jsonPath("$[0].target").value("Daily standup"))
                .andExpect(jsonPath("$[0].detail").value("mine.png"));
        deleteRequest("/api/meeting-attachments/" + mine).andExpect(status().isNotFound());
        getJson("/api/meeting-attachments/" + mine).andExpect(status().isNotFound());
        mvc.perform(get("/api/meeting-attachments/" + mine + "/content").with(signedIn()))
                .andExpect(status().isNotFound());

        // The organizer (a member here, not a meetings manager) removes someone else's file.
        jdbc.update("update meetings set created_by = 'u-3' where id = 'mtg-web-standup'");
        actAs(MARCUS);
        getJson(STANDUP).andExpect(jsonPath("$.attachments[0].canDelete").value(true));
        deleteRequest("/api/meeting-attachments/" + spec).andExpect(status().isNoContent());
        // Nobody is notified about a removal.
        assertThat(count("select count(*) from notifications where type = 'meeting_file' and message like 'removed%'"))
                .isZero();

        // A meetings manager removes any.
        actAs(MEMBER);
        upload(STANDUP, file("again.png", PNG)).andExpect(status().isCreated());
        actAs(MANAGER);
        deleteRequest("/api/meeting-attachments/" + idOf("again.png")).andExpect(status().isNoContent());
        assertThat(files("mtg-web-standup")).isZero();
    }

    @Test
    void aCancelledMeetingsFilesCanBeSeenButNotChanged() throws Exception {
        upload(REVIEW, file("checkout.png", PNG)).andExpect(status().isCreated());
        String id = idOf("checkout.png");
        jdbc.update("update meetings set cancelled_at = utc_timestamp(3), cancelled_by = 'u-4'"
                + " where id = 'mtg-web-review'");
        getJson(REVIEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.canUpload").value(false))
                .andExpect(jsonPath("$.attachments[0].canDelete").value(false));
        mvc.perform(get("/api/meeting-attachments/" + id + "/content").with(signedIn())).andExpect(status().isOk());
        upload(REVIEW, file("more.pdf", PDF)).andExpect(status().isConflict());
        actAs(MANAGER);
        deleteRequest("/api/meeting-attachments/" + id).andExpect(status().isConflict());
        assertThat(files("mtg-web-review")).isEqualTo(1);
    }

    @Test
    void aViewerIsRefusedBeforeBeingToldTheMeetingWasCancelled() throws Exception {
        upload(REVIEW, file("checkout.png", PNG)).andExpect(status().isCreated());
        jdbc.update("update meetings set cancelled_at = utc_timestamp(3), cancelled_by = 'u-4'"
                + " where id = 'mtg-web-review'");
        actAs(VIEWER);
        upload(REVIEW, file("more.pdf", PDF)).andExpect(status().isForbidden());
        deleteRequest("/api/meeting-attachments/" + idOf("checkout.png")).andExpect(status().isForbidden());
    }

    @Test
    void aMeetingWithALongTitleTakesFiles() throws Exception {
        String title = "Checkout regression triage with QA, design and the payments team, Sprint 14. ".repeat(2).substring(0, 80);
        assertThat(title).hasSize(80);
        jdbc.update("update meetings set title = ? where id = 'mtg-web-review'", title);
        upload(REVIEW, file("checkout.png", PNG)).andExpect(status().isCreated());
        getJson("/api/projects/p-web/activity?limit=1").andExpect(jsonPath("$[0].target", startsWith(title.substring(0, 50))));
        assertThat(jdbc.queryForObject("select max(char_length(target)) from activity", Integer.class)).isLessThanOrEqualTo(60);
        deleteRequest("/api/meeting-attachments/" + idOf("checkout.png")).andExpect(status().isNoContent());
    }

    @Test
    void anotherProjectsMeetingFilesAreOutOfReach() throws Exception {
        actAs(ADMIN);
        upload("/api/meetings/mtg-pay-sync/attachments", file("refunds.pdf", PDF)).andExpect(status().isCreated());
        String id = idOf("refunds.pdf");

        // Hana isn't on Payments API: nothing of its meeting's files, by the meeting or by the file's id.
        actAs(VIEWER);
        assertThat(getJson("/api/meetings/mtg-pay-sync/attachments").andReturn().getResponse().getStatus())
                .isIn(403, 404);
        assertThat(getJson("/api/meeting-attachments/" + id).andReturn().getResponse().getStatus()).isIn(403, 404);
        assertThat(mvc.perform(get("/api/meeting-attachments/" + id + "/content").with(signedIn())).andReturn()
                .getResponse().getStatus()).isIn(403, 404);
        assertThat(deleteRequest("/api/meeting-attachments/" + id).andReturn().getResponse().getStatus())
                .isIn(403, 404);
        assertThat(upload("/api/meetings/mtg-pay-sync/attachments", file("x.pdf", PDF)).andReturn().getResponse()
                .getStatus()).isIn(403, 404);
        assertThat(files("mtg-pay-sync")).isEqualTo(1);

        getJson("/api/meetings/mtg-none/attachments").andExpect(status().isNotFound());
        getJson("/api/meeting-attachments/ma-none").andExpect(status().isNotFound());
    }

    @Test
    void aFileWhoseBytesAreMissingOrUnreadableIsHandled() throws Exception {
        upload(REVIEW, file("checkout.png", PNG)).andExpect(status().isCreated());
        String id = idOf("checkout.png");
        jdbc.update("delete from meeting_attachment_files where attachment_id = ?", id);
        mvc.perform(get("/api/meeting-attachments/" + id + "/content").with(signedIn()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("This file is no longer available."));

        // An upload that can't be read is refused, and nothing of it is kept.
        MockMultipartFile unreadable = new MockMultipartFile("files", "spec.pdf", "application/pdf", PDF) {
            @Override
            public byte[] getBytes() throws IOException {
                // Only when the service reads it (the test request builder may read it too).
                boolean service = Arrays.stream(Thread.currentThread().getStackTrace())
                        .anyMatch(frame -> frame.getClassName().equals(MeetingAttachmentService.class.getName()));
                if (service) {
                    throw new IOException("Connection reset");
                }
                return super.getBytes();
            }
        };
        upload(REVIEW, file("ok.png", new byte[] {(byte) 0x89, 'P', 'N', 'G', 7}), unreadable)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.1']").value("Couldn’t read spec.pdf. Try attaching it again."));
        assertThat(files("mtg-web-review")).isEqualTo(1);
    }

    @Test
    void filesAttachedQuietlyAreAnnouncedTogetherAndOnce() throws Exception {
        // DevFlow's page sends files one by one (each can be followed and cancelled), quietly...
        upload(REVIEW + "?notify=false", file("checkout.png", PNG)).andExpect(status().isCreated());
        upload(REVIEW + "?notify=false", file("spec.pdf", PDF)).andExpect(status().isCreated());
        assertThat(count("select count(*) from notifications where type = 'meeting_file'")).isZero();
        // ...then announces them together: one notification each, naming both.
        String ids = "{\"attachmentIds\": [\"" + idOf("checkout.png") + "\", \"" + idOf("spec.pdf") + "\"]}";
        postJson(REVIEW + "/announce", ids).andExpect(status().isNoContent());
        List<Map<String, Object>> told = jdbc.queryForList("select user_id, message, excerpt from notifications"
                + " where type = 'meeting_file' order by user_id");
        assertThat(told).extracting(row -> row.get("user_id")).containsExactly("u-2", "u-4");
        assertThat(told.get(0)).containsEntry("message", "attached 2 files to")
                .containsEntry("excerpt", "checkout.png, spec.pdf");
        // Once: announcing them again tells nobody.
        postJson(REVIEW + "/announce", ids).andExpect(status().isNoContent());
        assertThat(count("select count(*) from notifications where type = 'meeting_file'")).isEqualTo(2);

        // Only your own files of this meeting count: someone else's, or another meeting's, are ignored.
        actAs(MANAGER);
        upload(REVIEW + "?notify=false", text("sofia.txt", "agenda")).andExpect(status().isCreated());
        upload(STANDUP + "?notify=false", text("standup.txt", "notes")).andExpect(status().isCreated());
        actAs(MEMBER);
        postJson(REVIEW + "/announce", "{\"attachmentIds\": [\"" + idOf("sofia.txt") + "\", \"" + idOf("standup.txt")
                + "\", \"ma-none\"]}").andExpect(status().isNoContent());
        assertThat(count("select count(*) from notifications where type = 'meeting_file'")).isEqualTo(2);
        postJson(REVIEW + "/announce", "{\"attachmentIds\": []}").andExpect(status().isBadRequest());

        // A viewer announces nothing.
        actAs(VIEWER);
        postJson(REVIEW + "/announce", ids).andExpect(status().isForbidden());
    }

    @Test
    void someoneWhoTurnedOffMeetingNotificationsIsntTold() throws Exception {
        actAs(MANAGER);
        patchJson("/api/me/preferences", "{\"meetings\": false}").andExpect(status().isOk());
        actAs(MEMBER);
        upload(REVIEW, file("checkout.png", PNG)).andExpect(status().isCreated());
        assertThat(jdbc.queryForList("select user_id from notifications where type = 'meeting_file'", String.class))
                .containsExactly("u-2");
    }

    @Test
    void theUploadReturnsTheListAsTheServerHasIt() throws Exception {
        String body = upload(REVIEW, file("checkout.png", PNG)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.attachments[0].id");
        assertThat(id).startsWith("ma");
        assertThat(jdbc.queryForObject("select content_sha256 from meeting_attachments where id = ?", String.class, id))
                .hasSize(64);
    }
}
