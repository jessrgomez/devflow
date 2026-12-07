package com.devflow.meeting;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingAttachmentRepository extends JpaRepository<MeetingAttachment, String> {

    List<MeetingAttachment> findByMeetingIdAndCategoryOrderByCreatedAtDescIdDesc(String meetingId, String category);

    long countByMeetingIdAndCategory(String meetingId, String category);

    boolean existsByMeetingIdAndCategoryAndContentSha256(String meetingId, String category, String contentSha256);
}
