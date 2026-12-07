package com.devflow.meeting;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingAttachmentRepository extends JpaRepository<MeetingAttachment, String> {

    List<MeetingAttachment> findByMeetingIdOrderByCreatedAtDescIdDesc(String meetingId);

    long countByMeetingId(String meetingId);

    boolean existsByMeetingIdAndContentSha256(String meetingId, String contentSha256);
}
