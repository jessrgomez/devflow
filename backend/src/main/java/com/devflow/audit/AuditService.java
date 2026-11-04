package com.devflow.audit;

import com.devflow.auth.AccessPolicy;
import com.devflow.common.CurrentUser;
import com.devflow.common.Ids;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The audit log of account operations. Entries are written in the caller's transaction,
 * so an operation that fails leaves no entry, and one that succeeds always has one.
 */
@Service
public class AuditService {

    public static final String TARGET_USER = "user";
    public static final String TARGET_PROJECT = "project";
    static final int PAGE_SIZE_MAX = 100;
    private static final int SUMMARY_MAX = 255;

    /** One entry as admins see it; actorId is null for the system. */
    public record EntryResponse(String id, String actorId, String action, String targetType, String targetId,
            String summary, Instant createdAt) {

        static EntryResponse from(AuditEntry entry) {
            return new EntryResponse(entry.getId(), entry.getActorId(), entry.getAction(), entry.getTargetType(),
                    entry.getTargetId(), entry.getSummary(), entry.getCreatedAt());
        }
    }

    public record EntryPage(List<EntryResponse> items, int page, int size, long totalItems, int totalPages) {
    }

    private final AuditRepository entries;
    private final CurrentUser currentUser;
    private final TimeSource time;
    private final AccessPolicy access;

    public AuditService(AuditRepository entries, CurrentUser currentUser, TimeSource time, AccessPolicy access) {
        this.entries = entries;
        this.currentUser = currentUser;
        this.time = time;
        this.access = access;
    }

    /** Something the signed-in user did to an account. */
    public void accountEvent(String action, String userId, String summary) {
        save(currentUser.id(), action, userId, summary);
    }

    /** A change to the workspace's settings, by the signed-in admin. */
    public void workspaceEvent(String action, String summary) {
        entries.save(new AuditEntry(Ids.newId("au"), currentUser.id(), action, "workspace", "workspace",
                Text.truncate(summary, SUMMARY_MAX), time.now()));
    }

    /** A change to a project's members or their project roles, by the signed-in user. */
    public void projectEvent(String action, String projectId, String summary) {
        entries.save(new AuditEntry(Ids.newId("au"), currentUser.id(), action, TARGET_PROJECT, projectId,
                Text.truncate(summary, SUMMARY_MAX), time.now()));
    }

    /** Something the system did to an account (no signed-in user), such as creating the first admin. */
    public void systemAccountEvent(String action, String userId, String summary) {
        save(null, action, userId, summary);
    }

    /** Admins only. Newest first; with a userId, only that account's entries. */
    @Transactional(readOnly = true)
    public EntryPage list(String userId, int page, int size) {
        access.requireManageUsers();
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, PAGE_SIZE_MAX));
        Page<AuditEntry> found = userId == null || userId.isBlank()
                ? entries.findAllByOrderByCreatedAtDesc(request)
                : entries.findByTargetTypeAndTargetIdOrderByCreatedAtDesc(TARGET_USER, userId, request);
        return new EntryPage(found.map(EntryResponse::from).getContent(), found.getNumber(), found.getSize(),
                found.getTotalElements(), found.getTotalPages());
    }

    private void save(String actorId, String action, String userId, String summary) {
        entries.save(new AuditEntry(Ids.newId("au"), actorId, action, TARGET_USER, userId,
                Text.truncate(summary, SUMMARY_MAX), time.now()));
    }
}
