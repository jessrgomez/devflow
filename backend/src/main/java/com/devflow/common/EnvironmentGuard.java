package com.devflow.common;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Which DevFlow environment this backend is (docs/environments/), checked before anything starts:
 * no database connection, no Flyway migration, until the settings make sense for it.
 *
 * <ul>
 * <li>Exactly one environment profile: {@code dev}, {@code uat} or {@code prod} ({@code it}: the
 * integration tests, only where their settings file is, never in the built jar). None, or two, stops
 * the start: there is no default.</li>
 * <li>{@code demo} (sample data with public passwords) only with {@code dev} or the tests; its
 * migrations never in {@code uat} or {@code prod}, which migrate {@code classpath:db/migration} only.</li>
 * <li>{@code uat} and {@code prod}: the database password must be given, and not the development
 * one; never the MySQL root account.</li>
 * <li>{@code prod}: secure cookies (both settings), and at least one browser origin, all https:// and
 * not this computer.</li>
 * <li>Flyway's own account (spring.flyway.user) is never root, and its own database address, if any,
 * passes the same name check.</li>
 * <li>The database's name must not name another environment ({@code devflow_uat} for {@code dev}...).
 * A name is a tripwire, not the isolation: that is each environment's own database account.</li>
 * </ul>
 *
 * The environment is then {@code devflow.environment} (GET /api/health reports it; the Android app
 * checks it before signing in and sending changes). It is taken from the profiles only: an
 * environment variable can't claim another one.
 */
public class EnvironmentGuard implements EnvironmentPostProcessor, Ordered {

    /** Environment profile → the name the API reports. */
    static final Map<String, String> ENVIRONMENTS = Map.of("dev", "dev", "uat", "uat", "prod", "prod", "it", "test");

    static final String DEMO = "demo";
    /** The schema's migrations (application.yml): the only Flyway location uat and prod may use. */
    static final String SCHEMA_MIGRATIONS = "classpath:db/migration";
    static final String DEV_PASSWORD = "devflow";
    /** Words in a database name that tie it to an environment. */
    private static final Set<String> NAME_WORDS = Set.of("dev", "uat", "prod", "test", "demo", "capture");

    /** The integration tests' settings (src/test/resources): on the classpath only when they run. */
    static final String TEST_SETTINGS = "application-it.yml";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        boolean testClasspath = new ClassPathResource(TEST_SETTINGS).exists();
        // Flyway's locations as Spring binds them (a list, indexed variables like SPRING_FLYWAY_LOCATIONS_0,
        // or a comma-separated value), not only the plain key.
        String locations = String.join(",", Binder.get(environment)
                .bind("spring.flyway.locations", Bindable.listOf(String.class)).orElse(List.of()));
        Function<String, String> property = key -> key.equals("spring.flyway.locations")
                ? (locations.isEmpty() ? null : locations) : read(environment, key);
        String name = check(List.of(environment.getActiveProfiles()), property, testClasspath);
        environment.getPropertySources()
                .addFirst(new MapPropertySource("devflowEnvironment", Map.of("devflow.environment", name)));
    }

    /** After the application*.yml files are loaded (ConfigDataEnvironmentPostProcessor). */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    /**
     * The environment's name; throws with what to change when the settings don't fit it.
     *
     * @param profiles the active profiles
     * @param property a setting's value with its placeholders resolved, null if unset; throws
     *                 IllegalArgumentException for one that can't be resolved (a required variable missing)
     */
    static String check(List<String> profiles, Function<String, String> property) {
        return check(profiles, property, true);
    }

    /** @param testClasspath whether the integration tests' settings are there (the {@code it} profile needs them) */
    static String check(List<String> profiles, Function<String, String> property, boolean testClasspath) {
        Set<String> chosen = new TreeSet<>(profiles);
        chosen.retainAll(ENVIRONMENTS.keySet());
        if (chosen.isEmpty()) {
            fail("No environment chosen. Set SPRING_PROFILES_ACTIVE to dev (dev,demo for the sample data), uat or prod."
                    + " Active profiles: " + (profiles.isEmpty() ? "none" : String.join(",", profiles)) + ".");
        }
        if (chosen.size() > 1) {
            fail("More than one environment chosen (" + String.join(", ", chosen) + "). Choose one of dev, uat, prod.");
        }
        String profile = chosen.iterator().next();
        if (profile.equals("it") && !testClasspath) {
            fail("The it profile is the integration tests' and only runs with them. Choose dev, uat or prod.");
        }
        String name = ENVIRONMENTS.get(profile);
        boolean deployed = profile.equals("uat") || profile.equals("prod");

        if (profiles.contains(DEMO) && deployed) {
            fail("The demo profile (sample accounts whose password is public) can't run with " + profile
                    + ". Remove demo from SPRING_PROFILES_ACTIVE.");
        }
        String url = required(property, "spring.datasource.url", "DEVFLOW_DB_NAME (and DEVFLOW_DB_HOST)");
        String user = required(property, "spring.datasource.username", "DEVFLOW_DB_USER");
        if ("root".equalsIgnoreCase(user)) {
            fail("The " + name + " backend can't use the MySQL root account. Give it its own account (DEVFLOW_DB_USER).");
        }
        if (deployed) {
            String password = required(property, "spring.datasource.password", "DEVFLOW_DB_PASSWORD");
            if (password.isBlank() || password.equals(DEV_PASSWORD)) {
                fail("Set DEVFLOW_DB_PASSWORD to this " + name + " database's own password (not empty, not the"
                        + " development one).");
            }
        }
        checkDatabaseName(name, databaseName(url));
        // Flyway may connect with its own account, and even its own address (spring.flyway.*).
        String flywayUser = property.apply("spring.flyway.user");
        if ("root".equalsIgnoreCase(flywayUser)) {
            fail("Flyway can't use the MySQL root account (SPRING_FLYWAY_USER). Give it the migration account.");
        }
        String flywayUrl = property.apply("spring.flyway.url");
        if (flywayUrl != null && !flywayUrl.isBlank()) {
            checkDatabaseName(name, databaseName(flywayUrl));
        }
        // The same sample accounts asked for directly (SPRING_FLYWAY_LOCATIONS=...,classpath:db/demo, a
        // parent like classpath:db that Flyway scans down into, a copy on disk): uat and prod migrate the
        // schema's own folder and nothing else. Unset is Flyway's own default, the same folder.
        String locations = deployed ? property.apply("spring.flyway.locations") : null;
        if (locations != null) {
            List<String> given = Arrays.stream(locations.split(",")).map(String::trim).filter(l -> !l.isEmpty()).toList();
            if (given.isEmpty() || !given.stream().allMatch(l -> l.equalsIgnoreCase(SCHEMA_MIGRATIONS))) {
                fail(profile + " migrates only " + SCHEMA_MIGRATIONS + " (no demo data, no other folder), not "
                        + locations + ". Unset SPRING_FLYWAY_LOCATIONS.");
            }
        }

        if (profile.equals("prod")) {
            // Both: devflow.* marks the CSRF cookie, server.* the session cookie.
            if (!Boolean.parseBoolean(property.apply("devflow.secure-cookies"))
                    || !Boolean.parseBoolean(property.apply("server.servlet.session.cookie.secure"))) {
                fail("prod needs DEVFLOW_SECURE_COOKIES=true (it is served over HTTPS), and nothing turning the"
                        + " session cookie's Secure flag off.");
            }
            String origins = required(property, "devflow.cors-allowed-origins", "DEVFLOW_CORS_ORIGINS");
            int given = 0;
            for (String origin : origins.split(",")) {
                String o = origin.trim().toLowerCase(Locale.ROOT);
                if (o.isEmpty()) {
                    continue;
                }
                if (!o.startsWith("https://") || o.contains("localhost") || o.contains("127.0.0.1")) {
                    fail("prod's DEVFLOW_CORS_ORIGINS must be the public https:// address, not " + origin.trim() + ".");
                }
                given++;
            }
            if (given == 0) {
                fail("Set DEVFLOW_CORS_ORIGINS to the public https:// address people open DevFlow at (it is empty).");
            }
        }
        return name;
    }

    /** Words of the database's name that belong to another environment stop the start. */
    static void checkDatabaseName(String environment, String database) {
        Set<String> words = new TreeSet<>(Arrays.asList(database.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")));
        words.retainAll(NAME_WORDS);
        Set<String> allowed = switch (environment) {
            // devflow_demo_capture: scripts/capture-demo-data.mjs
            case "dev" -> Set.of("dev", "demo", "capture");
            case "test" -> Set.of("test", "demo");
            default -> Set.of(environment);
        };
        for (String word : words) {
            if (!allowed.contains(word)) {
                fail("The " + environment + " backend is set to the database " + database + ", which looks like"
                        + " another environment's. Check DEVFLOW_DB_NAME.");
            }
        }
        if (environment.equals("uat") && !words.contains("uat")) {
            fail("The uat backend's database must be a UAT one (a name with uat, like devflow_uat), not " + database + ".");
        }
        // The tests wipe their database: never one that isn't named for them.
        if (environment.equals("test") && !words.contains("test")) {
            fail("The integration tests reset their database, so it must be a test one (like devflow_test), not "
                    + database + ".");
        }
    }

    /** The database in a jdbc:mysql://host:port/name?... address. */
    static String databaseName(String jdbcUrl) {
        try {
            String path = URI.create(jdbcUrl.substring("jdbc:".length())).getPath();
            return path == null ? "" : path.replaceFirst("^/", "");
        } catch (RuntimeException e) {
            fail("spring.datasource.url isn't a database address: check DEVFLOW_DB_HOST and DEVFLOW_DB_NAME.");
            return "";
        }
    }

    private static String required(Function<String, String> property, String key, String variable) {
        String value;
        try {
            value = property.apply(key);
        } catch (IllegalArgumentException e) {
            value = null;
        }
        if (value == null) {
            fail("Set " + variable + " for this environment (" + key + " has no value).");
        }
        return value;
    }

    private static String read(ConfigurableEnvironment environment, String key) {
        return environment.getProperty(key);
    }

    private static void fail(String message) {
        throw new IllegalStateException("DevFlow environment check: " + message);
    }
}
