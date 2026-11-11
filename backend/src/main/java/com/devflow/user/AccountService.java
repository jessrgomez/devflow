package com.devflow.user;

import com.devflow.audit.AuditService;
import com.devflow.auth.AccessPolicy;
import com.devflow.auth.DeviceSessions;
import com.devflow.auth.PasswordRules;
import com.devflow.auth.Permission;
import com.devflow.auth.Role;
import com.devflow.common.ConflictException;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
import com.devflow.common.ForbiddenException;
import com.devflow.common.Ids;
import com.devflow.common.Like;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.common.ValidationException;
import com.devflow.live.LiveUpdates;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admins managing people: new accounts, roles, deactivation, password resets,
 * and the removal policy (removal 30 days after deactivation, restore from
 * Removed). Mirrored by the frontend's src/utils/accountValidation.js and
 * src/utils/accountLifecycle.js. Every operation is written to the audit log.
 *
 * There must always be at least one active admin who can sign in, so the
 * workspace can never lock itself out. Removal is soft (deleted_at) and never
 * happens automatically.
 */
@Service
public class AccountService {

    static final int NAME_MIN = 2;
    static final int NAME_MAX = 80;
    static final int EMAIL_MAX = 160;
    static final int TITLE_MAX = 80;
    static final int PAGE_SIZE_MAX = 100;
    static final Set<String> STATUSES = Set.of("active", "deactivated", "removed");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    /** Avatar backgrounds (white initials stay above 4.5:1 contrast on all of them). */
    static final List<String> AVATAR_COLORS = List.of("#0070b8", "#00706a", "#6e4bd8", "#b54708", "#c11574",
            "#344054");

    private final UserRepository users;
    private final AccessPolicy access;
    private final CurrentUser currentUser;
    private final PasswordEncoder passwordEncoder;
    private final TimeSource time;
    private final LiveUpdates live;
    private final AuditService audit;
    private final DeviceSessions deviceSessions;

    public AccountService(UserRepository users, AccessPolicy access, CurrentUser currentUser,
            PasswordEncoder passwordEncoder, TimeSource time, LiveUpdates live, AuditService audit,
            DeviceSessions deviceSessions) {
        this.deviceSessions = deviceSessions;
        this.users = users;
        this.access = access;
        this.currentUser = currentUser;
        this.passwordEncoder = passwordEncoder;
        this.time = time;
        this.live = live;
        this.audit = audit;
    }

    /**
     * One page of one Team page tab, by name.
     *
     * @param status        active | deactivated | removed
     * @param query         matched against name and email (case-insensitive), or blank
     * @param role          a role value, or blank for every role
     * @param eligibleOnly  deactivated tab: only accounts that can be removed now
     */
    @Transactional(readOnly = true)
    public AccountPage list(String status, String query, String role, boolean eligibleOnly, int page, int size) {
        access.requireWorkspace(Permission.VIEW_USERS, "Only admins can see every account.");
        if (!STATUSES.contains(status)) {
            throw ValidationException.of("status", "Choose active, deactivated or removed.");
        }
        String roleFilter = Text.trimToNull(role);
        if (roleFilter != null && Role.fromValue(roleFilter).isEmpty()) {
            throw ValidationException.of("role", "Choose a role.");
        }
        String pattern = Like.contains(query);
        Instant now = time.now();
        Page<User> found = users.search(status, pattern, roleFilter, eligibleOnly,
                now.minus(AccountLifecycle.REMOVAL_AFTER),
                PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, PAGE_SIZE_MAX), Sort.by("name", "email")));
        return new AccountPage(found.map(user -> AccountResponse.from(user, now)).getContent(), found.getNumber(),
                found.getSize(), found.getTotalElements(), found.getTotalPages(),
                users.countByStatus(pattern, roleFilter));
    }

    /**
     * Admin accounts are the admins' own: making someone an admin, or changing, deactivating,
     * resetting, removing or restoring an admin, takes permissions.manage (only the admin role can
     * have it, see RoleGrants). Otherwise a role given users.manage in the permission matrix could
     * make itself an admin, or take over an admin's account, and so the permissions.
     */
    private void requireMayHandleAdmins(User target, Role newRole) {
        boolean touchesAdmin = newRole == Role.ADMIN || (target != null && target.getRole() == Role.ADMIN);
        if (touchesAdmin && !access.can(Permission.MANAGE_PERMISSIONS)) {
            throw new ForbiddenException("Only admins can add, change or reset an admin account.");
        }
    }

    @Transactional
    public AccountResponse create(AccountRequests.Create request) {
        access.requireManageUsers();
        requireMayHandleAdmins(null, Role.fromValue(request.role()).orElse(null));
        String name = Text.trim(request.name());
        String email = Text.trim(request.email()).toLowerCase(Locale.ROOT);
        String title = Text.trim(request.title());
        Role role = Role.fromValue(request.role()).orElse(null);
        String password = Objects.requireNonNullElse(request.password(), "");

        FieldErrors errors = new FieldErrors();
        checkName(errors, name);
        if (email.isEmpty()) {
            errors.add("email", "Enter an email address.");
        } else if (email.length() > EMAIL_MAX || !EMAIL.matcher(email).matches()) {
            errors.add("email", "Enter a valid email address, like name@company.com.");
        } else {
            users.findByEmailIgnoreCase(email).ifPresent(existing -> errors.add("email", existing.isRemoved()
                    ? "A removed account uses this email. Restore it from the Removed tab instead."
                    : "Someone in this workspace already uses this email."));
        }
        if (title.length() > TITLE_MAX) {
            errors.add("title", "Keep the job title under " + TITLE_MAX + " characters.");
        }
        if (role == null) {
            errors.add("role", "Choose a role.");
        }
        PasswordRules.check(errors, "password", password, email);
        errors.throwIfAny();

        User user = new User(Ids.newId("u"), name, initialsOf(name), email, title, avatarColorFor(email), role);
        user.setPassword(passwordEncoder.encode(password), time.now());
        users.save(user);
        audit.accountEvent("account.created", user.getId(), "Added " + name + " as " + role.value());
        return announce(user);
    }

    /** Changes role (users.manage) and/or active (users.deactivate). Fields left out of the body keep their value. */
    @Transactional
    public AccountResponse update(String userId, PatchBody changes) {
        if (changes.has("role") || !changes.has("active")) {
            access.requireManageUsers();
        }
        if (changes.has("active")) {
            access.requireWorkspace(Permission.DEACTIVATE_USERS, "Only admins can deactivate or reactivate accounts.");
        }
        // Before reading anyone: lock the admins, so the "keep one admin" check below sees every
        // concurrent change (two admins demoting each other wait for one another).
        List<User> usableAdmins = users.lockUsableAdmins();
        User user = require(userId);
        requireNotRemoved(user);
        Role role = Role.fromValue(changes.string("role", user.getRole().value())).orElse(null);
        boolean active = changes.bool("active", user.isActive());
        requireMayHandleAdmins(user, role);

        FieldErrors errors = new FieldErrors();
        if (role == null) {
            errors.add("role", "Choose a role.");
        }
        if (!active && user.getId().equals(currentUser.id())) {
            errors.add("active", "You can't deactivate your own account.");
        }
        boolean staysUsableAdmin = role == Role.ADMIN && active;
        boolean isUsableAdmin = user.getRole() == Role.ADMIN && user.isActive() && user.getPasswordHash() != null;
        if (errors.isEmpty() && isUsableAdmin && !staysUsableAdmin
                && usableAdmins.stream().noneMatch(admin -> !admin.getId().equals(user.getId()))) {
            errors.add(active ? "role" : "active",
                    "Keep at least one active admin, so someone can manage the workspace.");
        }
        errors.throwIfAny();

        Role roleBefore = user.getRole();
        boolean activeBefore = user.isActive();
        user.setRole(role);
        user.setActive(active, time.now());
        if (roleBefore != role) {
            audit.accountEvent("account.role_changed", user.getId(),
                    "Changed " + user.getName() + "'s role from " + roleBefore.value() + " to " + role.value());
        }
        if (activeBefore != active) {
            audit.accountEvent(active ? "account.reactivated" : "account.deactivated", user.getId(),
                    (active ? "Reactivated " : "Deactivated ") + user.getName());
        }
        if (activeBefore && !active) {
            deviceSessions.revokeAll(user.getId(), null, DeviceSessions.DEACTIVATED);
        }
        AccountResponse saved = announce(user); // user.saved first, then the account's sessions are checked
        live.accountChanged(user.getId());
        return saved;
    }

    /**
     * Settings > Profile: the signed-in person's own name, job title and avatar color. Email,
     * role and password are changed elsewhere (by an admin, or Change password).
     */
    @Transactional
    public UserResponse updateOwnProfile(PatchBody changes) {
        User user = require(currentUser.id());
        String name = Text.trim(changes.string("name", user.getName()));
        String title = Text.trim(changes.string("title", user.getTitle()));
        String color = changes.string("avatarColor", user.getAvatarColor());
        FieldErrors errors = new FieldErrors();
        checkName(errors, name);
        if (title.length() > TITLE_MAX) {
            errors.add("title", "Keep the job title under " + TITLE_MAX + " characters.");
        }
        if (!AVATAR_COLORS.contains(color)) {
            errors.add("avatarColor", "Choose a color.");
        }
        errors.throwIfAny();
        user.setProfile(name, initialsOf(name), title, color);
        live.userSaved(UserResponse.publicProfile(user)); // names and avatars everywhere update
        return UserResponse.from(user);
    }

    /** Sets a new temporary password. The person's open sessions are signed out. */
    @Transactional
    public void resetPassword(String userId, AccountRequests.PasswordReset request) {
        access.requireManageUsers();
        User user = require(userId);
        requireNotRemoved(user);
        requireMayHandleAdmins(user, null);
        String password = Objects.requireNonNullElse(request.password(), "");
        FieldErrors errors = new FieldErrors();
        PasswordRules.check(errors, "password", password, user.getEmail());
        errors.throwIfAny();
        user.setPassword(passwordEncoder.encode(password), time.now());
        deviceSessions.revokeAll(user.getId(), null, DeviceSessions.PASSWORD_RESET);
        audit.accountEvent("account.password_reset", user.getId(), "Reset " + user.getName() + "'s password");
        live.accountChanged(user.getId());
    }

    /**
     * Soft-removes an account that has been deactivated for at least 30 days. It disappears
     * from team lists and pickers; its tasks, messages, test runs and history stay.
     */
    @Transactional
    public AccountResponse remove(String userId) {
        access.requireWorkspace(Permission.REMOVE_USERS, "Only admins can remove accounts.");
        User user = require(userId);
        requireMayHandleAdmins(user, null);
        Instant now = time.now();
        if (user.getId().equals(currentUser.id())) {
            throw new ConflictException("You can't remove your own account.");
        }
        if (user.isRemoved()) {
            throw new ConflictException(user.getName() + " is already removed.");
        }
        if (user.isActive()) {
            throw new ConflictException("Deactivate " + user.getName() + " first. Accounts can be removed "
                    + days() + " days after they're deactivated.");
        }
        if (!AccountLifecycle.isEligibleForRemoval(user, now)) {
            throw new ConflictException(user.getName() + " was deactivated on " + day(user.getDeactivatedAt())
                    + ". Accounts can be removed " + days() + " days after they're deactivated, so from "
                    + day(AccountLifecycle.removableFrom(user)) + ".");
        }
        // Only deactivated accounts get here, and update() never deactivates the last active admin,
        // so removal can't take away the last admin either.

        user.markRemoved(now);
        deviceSessions.revokeAll(user.getId(), null, DeviceSessions.REMOVED);
        audit.accountEvent("account.removed", user.getId(), "Removed " + user.getName());
        AccountResponse saved = announce(user); // user.saved first, then the account's sessions are checked
        live.accountChanged(user.getId());
        return saved;
    }

    /** Brings a removed account back as deactivated; an admin can then reactivate it. */
    @Transactional
    public AccountResponse restore(String userId) {
        access.requireWorkspace(Permission.RESTORE_USERS, "Only admins can restore accounts.");
        User user = require(userId);
        requireMayHandleAdmins(user, null);
        if (!user.isRemoved()) {
            throw new ConflictException(user.getName() + " isn't removed.");
        }
        user.restore();
        audit.accountEvent("account.restored", user.getId(), "Restored " + user.getName() + " (deactivated)");
        return announce(user);
    }

    private User require(String userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("This person was not found."));
    }

    private static void requireNotRemoved(User user) {
        if (user.isRemoved()) {
            throw new ConflictException(user.getName() + " is removed. Restore the account first.");
        }
    }

    /** Tells every open page (user.saved) and returns the admin view. */
    private AccountResponse announce(User user) {
        live.userSaved(UserResponse.publicProfile(user)); // sent to everyone: no email
        return AccountResponse.from(user, time.now());
    }

    private static long days() {
        return AccountLifecycle.REMOVAL_AFTER.toDays();
    }

    private static LocalDate day(Instant instant) {
        return LocalDate.ofInstant(instant, ZoneOffset.UTC);
    }

    private static void checkName(FieldErrors errors, String name) {
        if (name.isEmpty()) {
            errors.add("name", "Enter a name.");
        } else if (name.length() < NAME_MIN) {
            errors.add("name", "Use at least " + NAME_MIN + " characters.");
        } else if (name.length() > NAME_MAX) {
            errors.add("name", "Keep the name under " + NAME_MAX + " characters.");
        }
    }

    /** "Hana Kim" -> "HK", "Priya" -> "PR". */
    static String initialsOf(String name) {
        String[] words = Arrays.stream(name.split("\\s+")).filter(word -> !word.isEmpty()).toArray(String[]::new);
        String initials = words.length == 1
                ? words[0].substring(0, Math.min(2, words[0].length()))
                : words[0].substring(0, 1) + words[words.length - 1].substring(0, 1);
        return initials.toUpperCase(Locale.ROOT);
    }

    /** The same email always gets the same color. */
    static String avatarColorFor(String email) {
        return AVATAR_COLORS.get(Math.floorMod(email.hashCode(), AVATAR_COLORS.size()));
    }
}
