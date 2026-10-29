package com.devflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

// Accounts live in the users table (AuthService), so Spring Boot's default
// in-memory user with a generated password is switched off.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class DevflowApplication {

    public static void main(String[] args) {
        SpringApplication.run(DevflowApplication.class, args);
    }
}
