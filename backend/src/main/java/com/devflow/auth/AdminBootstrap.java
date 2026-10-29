package com.devflow.auth;

import com.devflow.audit.AuditService;
import com.devflow.common.DevflowProperties;
import com.devflow.common.FieldErrors;
import com.devflow.common.Ids;
import com.devflow.common.Text;
import com.devflow.common.TimeSource;
import com.devflow.user.User;
import com.devflow.user.UserRepository;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The first admin of a new, empty database (the "prod" profile has no demo
 * accounts). When DEVFLOW_ADMIN_EMAIL and DEVFLOW_ADMIN_PASSWORD are set and
 * nobody can sign in as an admin yet, that account is created (or an existing
 * person with that email becomes an admin) on startup. Once an admin exists,
 * the settings are ignored, so they can't be used to take over an account later.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final DevflowProperties properties;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TimeSource time;
    private final AuditService audit;

    public AdminBootstrap(DevflowProperties properties, UserRepository users, PasswordEncoder passwordEncoder,
            TimeSource time, AuditService audit) {
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.time = time;
        this.audit = audit;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        DevflowProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        boolean hasAdmin = users.countUsableAdminsExcept("") > 0;
        if (!admin.isConfigured()) {
            if (!hasAdmin) {
                log.warn("Nobody can sign in as an admin. Set DEVFLOW_ADMIN_EMAIL and DEVFLOW_ADMIN_PASSWORD and "
                        + "restart to create the first admin account.");
            }
            return;
        }
        if (hasAdmin) {
            return;
        }

        String email = Text.trim(admin.email()).toLowerCase(Locale.ROOT);
        FieldErrors errors = new FieldErrors();
        PasswordRules.check(errors, "password", admin.password(), email);
        if (!errors.isEmpty()) {
            throw new IllegalStateException("DEVFLOW_ADMIN_PASSWORD is too weak: use 10 to 64 characters, "
                    + "not the email address.");
        }

        User user = users.findByEmailIgnoreCase(email).orElseGet(() -> {
            String name = Text.trim(admin.name()).isEmpty() ? "Administrator" : Text.trim(admin.name());
            return users.save(new User(Ids.newId("u"), name, "AD", email, "Administrator", "#344054", Role.ADMIN));
        });
        user.restore(); // an account removed earlier comes back: it is the one being made admin
        user.setRole(Role.ADMIN);
        user.setActive(true, time.now());
        user.setPassword(passwordEncoder.encode(admin.password()), time.now());
        audit.systemAccountEvent("account.bootstrap_admin", user.getId(),
                "Made " + user.getName() + " the first admin (DEVFLOW_ADMIN_EMAIL)");
        log.info("Created the first admin account for {}.", email);
    }
}
