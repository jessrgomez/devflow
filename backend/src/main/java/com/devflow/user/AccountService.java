package com.devflow.user;

import com.devflow.auth.AccessPolicy;
import com.devflow.auth.PasswordRules;
import com.devflow.auth.Role;
import com.devflow.common.CurrentUser;
import com.devflow.common.FieldErrors;
import com.devflow.common.Ids;
import com.devflow.common.NotFoundException;
import com.devflow.common.PatchBody;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.live.LiveUpdates;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admins managing people: new accounts, roles, deactivation and password
 * resets. Mirrored by the frontend's src/utils/accountValidation.js.
 *
 * There must always be at least one active admin who can sign in, so the
 * workspace can never lock itself out.
 */
@Service
public class AccountService {

    static final int NAME_MIN = 2;
    static final int NAME_MAX = 80;
    static final int EMAIL_MAX = 160;
    static final int TITLE_MAX = 80;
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

    public AccountService(UserRepository users, AccessPolicy access, CurrentUser currentUser,
            PasswordEncoder passwordEncoder, TimeSource time, LiveUpdates live) {
        this.users = users;
        this.access = access;
        this.currentUser = currentUser;
        this.passwordEncoder = passwordEncoder;
        this.time = time;
        this.live = live;
    }

    @Transactional
    public UserResponse create(AccountRequests.Create request) {
        access.requireManageUsers();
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
        } else if (users.existsByEmailIgnoreCase(email)) {
            errors.add("email", "Someone in this workspace already uses this email.");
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
        UserResponse saved = UserResponse.from(users.save(user));
        live.userSaved(saved);
        return saved;
    }

    /** Changes role and/or active. Fields left out of the body keep their value. */
    @Transactional
    public UserResponse update(String userId, PatchBody changes) {
        access.requireManageUsers();
        User user = require(userId);
        Role role = Role.fromValue(changes.string("role", user.getRole().value())).orElse(null);
        boolean active = changes.bool("active", user.isActive());

        FieldErrors errors = new FieldErrors();
        if (role == null) {
            errors.add("role", "Choose a role.");
        }
        if (!active && user.getId().equals(currentUser.id())) {
            errors.add("active", "You can't deactivate your own account.");
        }
        boolean staysUsableAdmin = role == Role.ADMIN && active;
        boolean isUsableAdmin = user.getRole() == Role.ADMIN && user.isActive() && user.getPasswordHash() != null;
        if (errors.isEmpty() && isUsableAdmin && !staysUsableAdmin && users.countUsableAdminsExcept(user.getId()) == 0) {
            errors.add(active ? "role" : "active", "Keep at least one active admin, so someone can manage the workspace.");
        }
        errors.throwIfAny();

        user.setRole(role);
        user.setActive(active);
        UserResponse saved = UserResponse.from(user);
        live.userSaved(saved);
        live.accountChanged(user.getId());
        return saved;
    }

    /** Sets a new temporary password. The person's open sessions are signed out. */
    @Transactional
    public void resetPassword(String userId, AccountRequests.PasswordReset request) {
        access.requireManageUsers();
        User user = require(userId);
        String password = Objects.requireNonNullElse(request.password(), "");
        FieldErrors errors = new FieldErrors();
        PasswordRules.check(errors, "password", password, user.getEmail());
        errors.throwIfAny();
        user.setPassword(passwordEncoder.encode(password), time.now());
        live.accountChanged(user.getId());
    }

    private User require(String userId) {
        return users.findById(userId).orElseThrow(() -> new NotFoundException("This person was not found."));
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
