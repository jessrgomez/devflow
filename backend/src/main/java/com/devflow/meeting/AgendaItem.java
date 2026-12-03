package com.devflow.meeting;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * One topic of a meeting's agenda (meeting_agenda_items), in the meeting's list order: a title,
 * details ('' when none) and the minutes it's expected to take (null when not given).
 */
@Embeddable
public record AgendaItem(String title, String description,
        @Column(name = "duration_minutes") Integer durationMinutes) {
}
