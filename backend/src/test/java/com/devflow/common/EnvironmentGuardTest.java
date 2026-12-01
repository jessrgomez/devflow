package com.devflow.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class EnvironmentGuardTest {

    private static final String URL = "jdbc:mysql://localhost:3306/%s?connectionTimeZone=UTC";

    /** Settings as a resolved environment would give them; "!" stands for an unresolvable placeholder. */
    private static Function<String, String> settings(String database, String user, String password, String... more) {
        Map<String, String> values = new HashMap<>();
        values.put("spring.datasource.url", URL.formatted(database));
        values.put("spring.datasource.username", user);
        values.put("spring.datasource.password", password);
        for (int i = 0; i < more.length; i += 2) {
            values.put(more[i], more[i + 1]);
        }
        return key -> {
            String value = values.get(key);
            if ("!".equals(value)) {
                throw new IllegalArgumentException("Could not resolve placeholder");
            }
            return value;
        };
    }

    private static final Function<String, String> LOCAL_DEV = settings("devflow", "devflow", "devflow");
    private static final Function<String, String> UAT =
            settings("devflow_uat", "devflow_uat_app", "a-long-uat-password");
    private static final Function<String, String> PROD = settings("devflow", "devflow", "a-long-prod-password",
            "devflow.secure-cookies", "true", "server.servlet.session.cookie.secure", "true",
            "devflow.cors-allowed-origins", "https://devflow.example.com");

    @Test
    void namesTheEnvironmentFromItsProfile() {
        assertThat(EnvironmentGuard.check(List.of("dev"), LOCAL_DEV)).isEqualTo("dev");
        assertThat(EnvironmentGuard.check(List.of("dev", "demo"), LOCAL_DEV)).isEqualTo("dev");
        assertThat(EnvironmentGuard.check(List.of("demo", "it"), settings("devflow_test", "devflow", "devflow")))
                .isEqualTo("test");
        assertThat(EnvironmentGuard.check(List.of("uat"), UAT)).isEqualTo("uat");
        assertThat(EnvironmentGuard.check(List.of("prod"), PROD)).isEqualTo("prod");
    }

    @Test
    void noEnvironmentIsNotADefault() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of(), LOCAL_DEV))
                .hasMessageContaining("No environment chosen");
        // Before Step 12 "demo" alone was the default: it no longer starts anything.
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("demo"), LOCAL_DEV))
                .hasMessageContaining("No environment chosen");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("staging"), LOCAL_DEV))
                .hasMessageContaining("No environment chosen");
    }

    @Test
    void twoEnvironmentsAreRefused() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("dev", "uat"), UAT))
                .hasMessageContaining("More than one environment");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat", "prod"), PROD))
                .hasMessageContaining("More than one environment");
    }

    @Test
    void demoDataNeverRunsWithUatOrProd() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat", "demo"), UAT))
                .hasMessageContaining("demo profile");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod", "demo"), PROD))
                .hasMessageContaining("demo profile");
    }

    @Test
    void uatAndProdNeedTheirOwnDatabasePassword() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"), settings("devflow_uat", "devflow_uat_app", "!")))
                .hasMessageContaining("DEVFLOW_DB_PASSWORD");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"), settings("devflow_uat", "devflow_uat_app", "devflow")))
                .hasMessageContaining("DEVFLOW_DB_PASSWORD");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod"), settings("devflow", "devflow", "",
                "devflow.secure-cookies", "true", "server.servlet.session.cookie.secure", "true", "devflow.cors-allowed-origins", "https://devflow.example.com")))
                .hasMessageContaining("DEVFLOW_DB_PASSWORD");
    }

    @Test
    void missingDatabaseSettingsStopTheStart() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"),
                key -> key.equals("spring.datasource.url") ? missing() : "x"))
                .hasMessageContaining("DEVFLOW_DB_NAME");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"), settings("devflow_uat", "!", "secret-password")))
                .hasMessageContaining("DEVFLOW_DB_USER");
    }

    @Test
    void neverTheRootAccount() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("dev"), settings("devflow_dev", "root", "")))
                .hasMessageContaining("root");
    }

    @Test
    void aDatabaseNamedForAnotherEnvironmentIsRefused() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("dev"), settings("devflow_uat", "devflow", "devflow")))
                .hasMessageContaining("another environment");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"), settings("devflow_dev", "u", "secret-password")))
                .hasMessageContaining("another environment");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"), settings("devflow", "u", "secret-password")))
                .hasMessageContaining("must be a UAT one");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod"), settings("devflow_test", "devflow", "secret-pw",
                "devflow.secure-cookies", "true", "server.servlet.session.cookie.secure", "true", "devflow.cors-allowed-origins", "https://devflow.example.com")))
                .hasMessageContaining("another environment");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("it", "demo"), settings("devflow", "devflow", "devflow")))
                .hasMessageContaining("must be a test one");
        assertThat(EnvironmentGuard.check(List.of("dev"), settings("devflow_dev", "devflow_dev_app", "x"))).isEqualTo("dev");
    }

    @Test
    void prodNeedsHttpsOriginsAndSecureCookies() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod"), settings("devflow", "devflow", "secret-pw",
                "devflow.secure-cookies", "false", "devflow.cors-allowed-origins", "https://devflow.example.com")))
                .hasMessageContaining("DEVFLOW_SECURE_COOKIES");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod"), settings("devflow", "devflow", "secret-pw",
                "devflow.secure-cookies", "true", "server.servlet.session.cookie.secure", "true", "devflow.cors-allowed-origins", "http://localhost:5173")))
                .hasMessageContaining("DEVFLOW_CORS_ORIGINS");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod"), settings("devflow", "devflow", "secret-pw",
                "devflow.secure-cookies", "true", "server.servlet.session.cookie.secure", "true", "devflow.cors-allowed-origins", "!")))
                .hasMessageContaining("DEVFLOW_CORS_ORIGINS");
        // Given but empty (DEVFLOW_CORS_ORIGINS= or only commas) is not an address either.
        for (String empty : List.of("", " , ")) {
            assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod"), settings("devflow", "devflow", "secret-pw",
                    "devflow.secure-cookies", "true", "server.servlet.session.cookie.secure", "true", "devflow.cors-allowed-origins", empty)))
                    .hasMessageContaining("DEVFLOW_CORS_ORIGINS");
        }
    }

    @Test
    void uatAndProdMigrateTheSchemaFolderOnly() {
        // The demo data, a parent Flyway scans down into, a copy on disk, nothing at all.
        for (String locations : List.of("classpath:db/migration,classpath:db/demo", "classpath:db",
                "classpath:db/migration,filesystem:/srv/demo-sql", "classpath:db/./demo", " , ")) {
            assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod"), settings("devflow", "devflow",
                    "a-long-prod-password", "devflow.secure-cookies", "true", "server.servlet.session.cookie.secure", "true",
                    "devflow.cors-allowed-origins", "https://devflow.example.com", "spring.flyway.locations", locations)))
                    .as(locations).hasMessageContaining("migrates only classpath:db/migration");
            assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"), settings("devflow_uat", "devflow_uat_app",
                    "a-long-uat-password", "spring.flyway.locations", locations)))
                    .as(locations).hasMessageContaining("migrates only classpath:db/migration");
        }
        // The default (application.yml), or unset (Flyway's default, the same folder).
        assertThat(EnvironmentGuard.check(List.of("uat"), settings("devflow_uat", "devflow_uat_app", "a-long-uat-password",
                "spring.flyway.locations", "classpath:db/migration"))).isEqualTo("uat");
        assertThat(EnvironmentGuard.check(List.of("uat"), UAT)).isEqualTo("uat");
        // DEV (dev,demo) keeps the demo data.
        assertThat(EnvironmentGuard.check(List.of("dev", "demo"), settings("devflow_dev", "devflow_dev_app", "x",
                "spring.flyway.locations", "classpath:db/migration,classpath:db/demo"))).isEqualTo("dev");
    }

    @Test
    void readsTheLocationsAsSpringBindsThem() {
        // Indexed variables (SPRING_FLYWAY_LOCATIONS_0/_1) never show under the plain key; the binder sees them.
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("uat");
        // application.yml's plain value, and above it (like environment variables) an indexed list.
        environment.getPropertySources().addLast(new MapPropertySource("applicationYml", Map.of(
                "spring.datasource.url", URL.formatted("devflow_uat"),
                "spring.datasource.username", "devflow_uat_app",
                "spring.datasource.password", "a-long-uat-password",
                "spring.flyway.locations", "classpath:db/migration")));
        environment.getPropertySources().addFirst(new MapPropertySource("variables", Map.of(
                "spring.flyway.locations[0]", "classpath:db/migration",
                "spring.flyway.locations[1]", "classpath:db/demo")));
        assertThat(environment.getProperty("spring.flyway.locations")).isEqualTo("classpath:db/migration");
        assertThatThrownBy(() -> new EnvironmentGuard().postProcessEnvironment(environment, new SpringApplication()))
                .hasMessageContaining("migrates only classpath:db/migration");
    }

    @Test
    void theTestProfileNeverRunsOutsideTheTests() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("it", "demo"),
                settings("devflow_test", "devflow", "devflow"), false))
                .hasMessageContaining("only runs with them");
    }

    @Test
    void flywaysOwnAccountAndAddressAreCheckedToo() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"), settings("devflow_uat", "devflow_uat_app",
                "a-long-uat-password", "spring.flyway.user", "root")))
                .hasMessageContaining("SPRING_FLYWAY_USER");
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("uat"), settings("devflow_uat", "devflow_uat_app",
                "a-long-uat-password", "spring.flyway.url", URL.formatted("devflow_dev"))))
                .hasMessageContaining("another environment");
    }

    @Test
    void prodsSessionCookieMustBeSecureToo() {
        assertThatThrownBy(() -> EnvironmentGuard.check(List.of("prod"), settings("devflow", "devflow", "secret-pw",
                "devflow.secure-cookies", "true", "server.servlet.session.cookie.secure", "false",
                "devflow.cors-allowed-origins", "https://devflow.example.com")))
                .hasMessageContaining("Secure flag");
    }

    @Test
    void anEnvironmentVariableCantClaimAnotherEnvironment() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "spring.datasource.url", URL.formatted("devflow_uat"),
                "spring.datasource.username", "devflow_uat_app",
                "spring.datasource.password", "a-long-uat-password",
                "devflow.environment", "prod")));
        environment.setActiveProfiles("uat");
        new EnvironmentGuard().postProcessEnvironment(environment, new SpringApplication());
        assertThat(environment.getProperty("devflow.environment")).isEqualTo("uat");
    }

    @Test
    void anUnresolvablePlaceholderInTheRealEnvironmentIsReportedByName() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "spring.datasource.url", URL.formatted("devflow_uat"),
                "spring.datasource.username", "devflow_uat_app",
                "spring.datasource.password", "${DEVFLOW_TEST_SURELY_UNSET_PASSWORD}")));
        environment.setActiveProfiles("uat");
        assertThatThrownBy(() -> new EnvironmentGuard().postProcessEnvironment(environment, new SpringApplication()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DEVFLOW_DB_PASSWORD");
    }

    private static String missing() {
        throw new IllegalArgumentException("Could not resolve placeholder");
    }
}
