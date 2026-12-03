package com.devflow.settings;

import com.devflow.audit.AuditService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.PasswordRules;
import com.devflow.auth.Permission;
import com.devflow.common.CurrentUser;
import com.devflow.common.DevflowProperties;
import com.devflow.common.FieldErrors;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
import com.devflow.user.AccountLifecycle;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Settings (step 4d):
 *   - personal: notification preferences (everyone, for themselves; the profile is in AccountService)
 *   - workspace: name and session timeout (admins, settings.manage_system), with a read-only security
 *     overview; changes are audited and reach every open page live
 * Project settings are the project's details (ProjectService.update, settings.manage_project).
 */
@Service
public class SettingsService {

    /** The session timeouts an admin can choose, in minutes: 1, 4, 8, 12 and 24 hours. */
    public static final List<Integer> SESSION_TIMEOUTS = List.of(60, 240, 480, 720, 1440);
    static final int NAME_MIN = 2;
    static final int NAME_MAX = 60;

    public record Preferences(boolean assigned, boolean mentions, boolean discussions, boolean bugUpdates,
            boolean meetings) {

        static Preferences of(NotificationPreferences preferences) {
            return new Preferences(preferences.isAssigned(), preferences.isMentions(), preferences.isDiscussions(),
                    preferences.isBugUpdates(), preferences.isMeetings());
        }
    }

    /** What every signed-in page may know about the workspace. */
    public record Workspace(String name, int sessionTimeoutMinutes) {
    }

    /** Read-only facts about how the workspace is protected (configured in application.yml / the environment). */
    public record Security(int passwordMinLength, int passwordMaxLength, int loginMaxFailures, int loginLockMinutes,
            long accountRemovalDays, boolean secureCookies, boolean csrfProtection, boolean githubWebhookConfigured,
            boolean deployTokenConfigured) {
    }

    public record SystemSettings(String name, int sessionTimeoutMinutes, List<Integer> sessionTimeoutChoices,
            Instant updatedAt, Security security) {
    }

    private final NotificationPreferencesRepository preferences;
    private final WorkspaceSettingsRepository workspace;
    private final CurrentUser currentUser;
    private final AccessPolicy access;
    private final AuditService audit;
    private final LiveUpdates live;
    private final TimeSource time;
    private final DevflowProperties properties;

    public SettingsService(NotificationPreferencesRepository preferences, WorkspaceSettingsRepository workspace,
            CurrentUser currentUser, AccessPolicy access, AuditService audit, LiveUpdates live, TimeSource time,
            DevflowProperties properties) {
        this.preferences = preferences;
        this.workspace = workspace;
        this.currentUser = currentUser;
        this.access = access;
        this.audit = audit;
        this.live = live;
        this.time = time;
        this.properties = properties;
    }

    // ---------- Personal ----------

    @Transactional(readOnly = true)
    public Preferences myPreferences() {
        String me = currentUser.id();
        return Preferences.of(preferences.findById(me).orElseGet(() -> new NotificationPreferences(me)));
    }

    /** Fields left out of the body keep their value. */
    @Transactional
    public Preferences updateMyPreferences(PatchBody changes) {
        String me = currentUser.id();
        NotificationPreferences mine = preferences.findById(me).orElseGet(() -> new NotificationPreferences(me));
        mine.set(changes.bool("assigned", mine.isAssigned()), changes.bool("mentions", mine.isMentions()),
                changes.bool("discussions", mine.isDiscussions()), changes.bool("bugUpdates", mine.isBugUpdates()),
                changes.bool("meetings", mine.isMeetings()));
        return Preferences.of(preferences.save(mine));
    }

    /** NotificationService asks before notifying someone: may this kind reach them? */
    @Transactional(readOnly = true)
    public boolean wants(String userId, String type) {
        return preferences.findById(userId).map(found -> found.wants(type)).orElse(true);
    }

    // ---------- Workspace ----------

    @Transactional(readOnly = true)
    public Workspace workspace() {
        WorkspaceSettings settings = current();
        return new Workspace(settings.getWorkspaceName(), settings.getSessionTimeoutMinutes());
    }

    /** For a new sign-in: how long the session lasts without a request. */
    @Transactional(readOnly = true)
    public int sessionTimeoutSeconds() {
        return workspace.findById(WorkspaceSettings.ID).map(WorkspaceSettings::getSessionTimeoutMinutes).orElse(480)
                * 60;
    }

    @Transactional(readOnly = true)
    public SystemSettings systemSettings() {
        requireManageSystem();
        return systemResponse(current());
    }

    /** Any of workspaceName, sessionTimeoutMinutes; audited, and every open page hears about it. */
    @Transactional
    public SystemSettings updateSystemSettings(PatchBody changes) {
        requireManageSystem();
        WorkspaceSettings settings = current();
        String name = Text.trim(changes.string("workspaceName", settings.getWorkspaceName()));
        Integer timeout = changes.integer("sessionTimeoutMinutes", settings.getSessionTimeoutMinutes());

        FieldErrors errors = new FieldErrors();
        if (name.length() < NAME_MIN) {
            errors.add("workspaceName", "Use at least " + NAME_MIN + " characters.");
        } else if (name.length() > NAME_MAX) {
            errors.add("workspaceName", "Keep the name under " + NAME_MAX + " characters (now " + name.length() + ").");
        }
        if (timeout == null || !SESSION_TIMEOUTS.contains(timeout)) {
            errors.add("sessionTimeoutMinutes", "Choose 1, 4, 8, 12 or 24 hours.");
        }
        errors.throwIfAny();

        List<String> changed = new ArrayList<>();
        if (!name.equals(settings.getWorkspaceName())) {
            changed.add("name from “" + settings.getWorkspaceName() + "” to “" + name + "”");
        }
        if (timeout != settings.getSessionTimeoutMinutes()) {
            changed.add("session timeout from " + hours(settings.getSessionTimeoutMinutes()) + " to " + hours(timeout));
        }
        if (changed.isEmpty()) {
            return systemResponse(settings);
        }
        settings.set(name, timeout, time.now());
        audit.workspaceEvent("workspace.settings_changed", "Changed the workspace " + String.join(" and ", changed));
        live.workspaceSaved(new Workspace(name, timeout));
        return systemResponse(settings);
    }

    private void requireManageSystem() {
        access.requireWorkspace(Permission.MANAGE_SYSTEM_SETTINGS, "Only admins can change workspace settings.");
    }

    private WorkspaceSettings current() {
        return workspace.findById(WorkspaceSettings.ID)
                .orElseThrow(() -> new IllegalStateException("workspace_settings has no row 1 (see V9__settings.sql)"));
    }

    private SystemSettings systemResponse(WorkspaceSettings settings) {
        DevflowProperties.Integrations integrations = properties.integrations();
        Security security = new Security(PasswordRules.MIN_LENGTH, PasswordRules.MAX_LENGTH,
                com.devflow.auth.LoginThrottle.MAX_FAILURES, (int) com.devflow.auth.LoginThrottle.WINDOW.toMinutes(),
                AccountLifecycle.REMOVAL_AFTER.toDays(), properties.secureCookies(), true,
                !Text.trim(integrations.githubWebhookSecret()).isEmpty(), !Text.trim(integrations.deployToken()).isEmpty());
        return new SystemSettings(settings.getWorkspaceName(), settings.getSessionTimeoutMinutes(), SESSION_TIMEOUTS,
                settings.getUpdatedAt(), security);
    }

    private static String hours(int minutes) {
        int hours = minutes / 60;
        return hours + (hours == 1 ? " hour" : " hours");
    }
}
