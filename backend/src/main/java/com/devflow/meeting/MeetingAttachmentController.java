package com.devflow.meeting;

import com.devflow.common.InlineFiles;
import com.devflow.meeting.MeetingAttachmentResponses.Attachment;
import com.devflow.meeting.MeetingAttachmentResponses.Download;
import com.devflow.meeting.MeetingAttachmentResponses.MeetingAttachments;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** meetingService.js: a meeting's attached files (MeetingAttachmentService has the rules). */
@RestController
@RequestMapping("/api")
public class MeetingAttachmentController {

    private final MeetingAttachmentService attachments;

    public MeetingAttachmentController(MeetingAttachmentService attachments) {
        this.attachments = attachments;
    }

    @GetMapping("/meetings/{meetingId}/attachments")
    public MeetingAttachments list(@PathVariable String meetingId) {
        return attachments.list(meetingId);
    }

    /**
     * Attaches the "files" parts; returns the meeting's files as they are now. notify=false attaches
     * them quietly, for announcing them together later.
     */
    @PostMapping(path = "/meetings/{meetingId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MeetingAttachments upload(@PathVariable String meetingId,
            @RequestPart(name = "files", required = false) List<MultipartFile> files,
            @RequestParam(name = "notify", defaultValue = "true") boolean notify) {
        return attachments.upload(meetingId, files, notify);
    }

    /** { attachmentIds }: one notification about the signed-in user's quietly attached files. */
    @PostMapping("/meetings/{meetingId}/attachments/announce")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void announce(@PathVariable String meetingId, @RequestBody AnnounceRequest request) {
        attachments.announce(meetingId, request == null ? null : request.attachmentIds());
    }

    /** The files to announce. */
    public record AnnounceRequest(List<String> attachmentIds) {
    }

    @GetMapping("/meeting-attachments/{attachmentId}")
    public Attachment get(@PathVariable String attachmentId) {
        return attachments.get(attachmentId);
    }

    /** The file, shown in the browser (images, PDFs, text) or, with download=true or for Office files, saved. */
    @GetMapping("/meeting-attachments/{attachmentId}/content")
    public ResponseEntity<byte[]> content(@PathVariable String attachmentId,
            @RequestParam(name = "download", defaultValue = "false") boolean download) {
        Download file = attachments.download(attachmentId);
        return download || file.saveOnly()
                ? InlineFiles.download(file.name(), file.contentType(), file.content())
                : InlineFiles.response(file.name(), file.contentType(), file.content());
    }

    @DeleteMapping("/meeting-attachments/{attachmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String attachmentId) {
        attachments.delete(attachmentId);
    }
}
