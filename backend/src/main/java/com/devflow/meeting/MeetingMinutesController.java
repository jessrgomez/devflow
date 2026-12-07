package com.devflow.meeting;

import com.devflow.common.Versions;
import com.devflow.meeting.MinutesResponses.ContentRequest;
import com.devflow.meeting.MinutesResponses.Detail;
import com.devflow.meeting.MinutesResponses.Export;
import com.devflow.meeting.MinutesResponses.ItemRequest;
import com.devflow.meeting.MinutesResponses.Overview;
import com.devflow.meeting.MinutesResponses.RevisionView;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** meetingMinutesService.js: Minutes of Meeting (MeetingMinutesService has the rules). */
@RestController
@RequestMapping("/api")
public class MeetingMinutesController {

    private final MeetingMinutesService minutes;

    public MeetingMinutesController(MeetingMinutesService minutes) {
        this.minutes = minutes;
    }

    @GetMapping("/meetings/{meetingId}/minutes")
    public Overview overview(@PathVariable String meetingId) {
        return minutes.overview(meetingId);
    }

    @GetMapping("/meetings/{meetingId}/minutes/{date}")
    public Detail detail(@PathVariable String meetingId, @PathVariable String date) {
        return minutes.detail(meetingId, date(date));
    }

    @GetMapping("/meetings/{meetingId}/minutes/{date}/template")
    public MinutesContent template(@PathVariable String meetingId, @PathVariable String date) {
        return minutes.template(meetingId, date(date));
    }

    @PostMapping("/meetings/{meetingId}/minutes/{date}")
    @ResponseStatus(HttpStatus.CREATED)
    public Detail create(@PathVariable String meetingId, @PathVariable String date,
            @RequestBody ContentRequest request) {
        return minutes.create(meetingId, date(date), request == null ? null : request.content());
    }

    /** Uploads minutes documents ("files" parts: PDF, .docx or text) for the date. */
    @PostMapping(path = "/meetings/{meetingId}/minutes/{date}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Overview uploadDocument(@PathVariable String meetingId, @PathVariable String date,
            @RequestPart(name = "files", required = false) List<MultipartFile> files) {
        return minutes.uploadDocument(meetingId, date(date), files);
    }

    @PutMapping("/meeting-minutes/{minutesId}/draft")
    public Detail saveDraft(@PathVariable String minutesId, @RequestBody ContentRequest request,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return minutes.saveDraft(minutesId, request == null ? null : request.content(), Versions.fromIfMatch(ifMatch));
    }

    @PostMapping("/meeting-minutes/{minutesId}/publish")
    public Detail publish(@PathVariable String minutesId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return minutes.publish(minutesId, Versions.fromIfMatch(ifMatch));
    }

    @PostMapping("/meeting-minutes/{minutesId}/revise")
    public Detail revise(@PathVariable String minutesId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return minutes.revise(minutesId, Versions.fromIfMatch(ifMatch));
    }

    /** Discards the revision in progress, or deletes never-published minutes. */
    @DeleteMapping("/meeting-minutes/{minutesId}/draft")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discard(@PathVariable String minutesId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        minutes.discard(minutesId, Versions.fromIfMatch(ifMatch));
    }

    @PostMapping("/meeting-minutes/{minutesId}/archive")
    public Detail archive(@PathVariable String minutesId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        return minutes.archive(minutesId, Versions.fromIfMatch(ifMatch));
    }

    @GetMapping("/meeting-minutes/{minutesId}/revisions/{revision}")
    public RevisionView revision(@PathVariable String minutesId, @PathVariable int revision) {
        return minutes.revision(minutesId, revision);
    }

    @PatchMapping("/meeting-minutes/{minutesId}/action-items/{itemId}")
    public Detail updateItem(@PathVariable String minutesId, @PathVariable String itemId,
            @RequestBody ItemRequest request) {
        return minutes.updateItem(minutesId, itemId, request == null ? null : request.status());
    }

    /** The minutes as a file to save: format pdf (default) or docx; revision n, or draft=true. */
    @GetMapping("/meeting-minutes/{minutesId}/export")
    public ResponseEntity<byte[]> export(@PathVariable String minutesId,
            @RequestParam(name = "format", defaultValue = "pdf") String format,
            @RequestParam(name = "revision", required = false) Integer revision,
            @RequestParam(name = "draft", defaultValue = "false") boolean draft) {
        // The data is read in a transaction; the file is made after it (MeetingMinutesService.render).
        Export file = MeetingMinutesService.render(minutes.export(minutesId, format, revision, draft));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(file.fileName(), StandardCharsets.UTF_8)
                .build());
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Content-Security-Policy", "default-src 'none'; sandbox");
        headers.setCacheControl("private, no-store");
        return new ResponseEntity<>(file.content(), headers, HttpStatus.OK);
    }

    private static LocalDate date(String text) {
        LocalDate date = MeetingWorkflows.parseDate(text, "date", "Use a date like 2026-12-07.");
        if (date == null) {
            throw com.devflow.common.ValidationException.of("date", "Use a date like 2026-12-07.");
        }
        return date;
    }
}
