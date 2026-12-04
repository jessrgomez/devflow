package com.devflow.meeting;

import java.util.List;

/** POST /api/meetings/{meetingId}/work-items body: the tasks, stories or bugs to link (by id). */
public record WorkItemsRequest(List<String> taskIds) {
}
