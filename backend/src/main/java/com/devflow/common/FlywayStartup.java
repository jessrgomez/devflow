package com.devflow.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * What Flyway does on start-up. {@code devflow.db-migrate} true (dev, uat, the tests: the default):
 * apply new migrations. False (prod unless DEVFLOW_DB_MIGRATE=true): only validate, which stops the
 * start when a migration hasn't been applied yet, schema or data, so the app never runs without it.
 */
@Configuration
public class FlywayStartup {

    @Bean
    FlywayMigrationStrategy flywayMigrationStrategy(@Value("${devflow.db-migrate:true}") boolean migrate) {
        return flyway -> {
            if (migrate) {
                flyway.migrate();
            } else {
                flyway.validate();
            }
        };
    }
}
