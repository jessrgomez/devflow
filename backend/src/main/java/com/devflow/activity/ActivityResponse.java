package com.devflow.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/** detail and excerpt are left out when empty, like the frontend's mock entries. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ActivityResponse(String id, String projectId, String type, String actorId, String action,
        String target, String detail, String excerpt, Instant createdAt) {

    public static ActivityResponse from(Activity activity) {
        return new ActivityResponse(activity.getId(), activity.getProjectId(), activity.getType(),
                activity.getActorId(), activity.getAction(), activity.getTarget(), activity.getDetail(),
                activity.getExcerpt(), activity.getCreatedAt());
    }
}
