package com.devflow.common;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class FlywayStartupTest {

    @Test
    void migratesWhenAsked() {
        Flyway flyway = mock(Flyway.class);
        new FlywayStartup().flywayMigrationStrategy(true).migrate(flyway);
        verify(flyway).migrate();
        verify(flyway, never()).validate();
    }

    @Test
    void otherwiseOnlyValidatesAndNeverChangesTheDatabase() {
        Flyway flyway = mock(Flyway.class);
        new FlywayStartup().flywayMigrationStrategy(false).migrate(flyway);
        verify(flyway).validate();
        verify(flyway, never()).migrate();
    }
}
