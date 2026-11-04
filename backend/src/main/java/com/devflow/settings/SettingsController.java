package com.devflow.settings;

import com.devflow.common.PatchBody;
import com.devflow.user.AccountService;
import com.devflow.user.UserResponse;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Settings: your profile and notifications, and (admins) the workspace's. See SettingsService. */
@RestController
@RequestMapping("/api")
public class SettingsController {

    private final SettingsService settings;
    private final AccountService accounts;

    public SettingsController(SettingsService settings, AccountService accounts) {
        this.settings = settings;
        this.accounts = accounts;
    }

    /** Your name, job title and avatar color: { name?, title?, avatarColor? }. */
    @PatchMapping("/me")
    public UserResponse updateProfile(@RequestBody Map<String, Object> changes) {
        return accounts.updateOwnProfile(new PatchBody(changes));
    }

    @GetMapping("/me/preferences")
    public SettingsService.Preferences preferences() {
        return settings.myPreferences();
    }

    /** { assigned?, mentions?, discussions?, bugUpdates? }: which notifications you get. */
    @PatchMapping("/me/preferences")
    public SettingsService.Preferences updatePreferences(@RequestBody Map<String, Object> changes) {
        return settings.updateMyPreferences(new PatchBody(changes));
    }

    /** The workspace's name and session timeout, for every signed-in page. */
    @GetMapping("/workspace")
    public SettingsService.Workspace workspace() {
        return settings.workspace();
    }

    @GetMapping("/admin/settings")
    public SettingsService.SystemSettings systemSettings() {
        return settings.systemSettings();
    }

    /** Admins: { workspaceName?, sessionTimeoutMinutes? }. */
    @PatchMapping("/admin/settings")
    public SettingsService.SystemSettings updateSystemSettings(@RequestBody Map<String, Object> changes) {
        return settings.updateSystemSettings(new PatchBody(changes));
    }
}
