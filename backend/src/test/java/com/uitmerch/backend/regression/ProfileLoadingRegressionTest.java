package com.uitmerch.backend.regression;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import static org.assertj.core.api.Assertions.*;

/** Exercise the real Boot startup lifecycle and production YAML without opening a database. */
class ProfileLoadingRegressionTest {
    @TempDir Path directory;

    private ConfigurableApplicationContext start(String profile, Map<String, Object> exported, String... overrides) {
        var environment = new StandardEnvironment();
        environment.getPropertySources().replace("systemEnvironment",
                new SystemEnvironmentPropertySource("systemEnvironment", exported));
        var app = new SpringApplication(EmptyApplication.class);
        app.setEnvironment(environment);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setRegisterShutdownHook(false);
        var args = new ArrayList<>(List.of(
                "--spring.config.location=file:src/main/resources/application.yaml",
                "--uitmerch.dotenv.enabled=true",
                "--uitmerch.test.enabled=true",
                "--uitmerch.dotenv.directory=" + directory,
                "--spring.main.banner-mode=off",
                "--logging.level.root=OFF"));
        if (!profile.isEmpty()) args.add("--spring.profiles.active=" + profile);
        for (String override : overrides) {
            String key = override.substring(0, override.indexOf('=') + 1);
            args.removeIf(argument -> argument.startsWith(key));
            args.add(override);
        }
        return app.run(args.toArray(String[]::new));
    }

    private void write(String profile, String extra) throws Exception {
        Files.writeString(directory.resolve(".env." + profile), """
                APP_JWT_SECRET=private-profile-loading-fixture-signing-key-2026
                APP_CORS_ALLOWED_ORIGINS=https://frontend.example.test
                MAIL_USERNAME=fixture@example.test
                MAIL_PASSWORD=fixture
                SUPABASE_STORAGE_ENDPOINT=https://storage.example.test
                SUPABASE_STORAGE_REGION=test-region
                SUPABASE_STORAGE_S3_ACCESS_KEY_ID=fixture
                SUPABASE_STORAGE_S3_SECRET_KEY=fixture
                SUPABASE_PROJECT_URL=https://storage.example.test
                PROFILE_CANARY=%s
                SERVER_PORT=18080
                PORT=19090
                """.formatted(profile) + extra);
    }

    @ParameterizedTest
    @CsvSource({"local,local,local"})
    void eachProfileLoadsOnlyItsOwnFile(String active, String file, String deployment) throws Exception {
        for (String other : List.of("local", "docker", "test", "production")) {
            write(other, other.equals("test") ? "APP_ENVIRONMENT=test\n" : "");
        }
        Files.writeString(directory.resolve(".env"), "LEGACY_CANARY=must-never-load\nPORT=invalid\n");
        try (var context = start(active, Map.of())) {
            var env = context.getEnvironment();
            assertThat(env.getProperty("PROFILE_CANARY")).isEqualTo(file);
            assertThat(env.getProperty("LEGACY_CANARY")).isNull();
            assertThat(env.getProperty("app.environment")).isEqualTo(deployment);
            assertThat(env.getProperty("server.port")).isEqualTo("19090");
            assertThat(env.getProperty("spring.flyway.enabled", Boolean.class)).isEqualTo(!file.equals("local"));
            assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto"))
                    .isEqualTo(file.equals("local") ? "create-drop" : "none");
            assertThat(env.getProperty("spring.h2.console.enabled", Boolean.class)).isEqualTo(file.equals("local"));
            if (file.equals("local")) assertThat(env.getProperty("spring.datasource.url")).startsWith("jdbc:h2:mem:");
        }
    }

    @Test void externalVariablesAndCommandLineOverrideFileValues() throws Exception {
        write("local", "SPRING_DATASOURCE_URL=jdbc:postgresql://must-not-use/production\n");
        try (var context = start("local", Map.of("APP_JWT_SECRET", "exported-secret", "PORT", "20000",
                "SPRING_DATASOURCE_URL", "jdbc:h2:mem:exported"),
                "--server.port=0", "--app.cors.allowed-origins=http://localhost:9999")) {
            var env = context.getEnvironment();
            assertThat(env.getProperty("app.jwt.secret")).isEqualTo("exported-secret");
            assertThat(env.getProperty("server.port")).isEqualTo("0");
            assertThat(env.getProperty("app.cors.allowed-origins")).isEqualTo("http://localhost:9999");
            assertThat(env.getProperty("spring.datasource.url")).startsWith("jdbc:h2:mem:");
        }
    }

    @Test void hostedProductionNeedsNoFileAndCannotReadLegacyOrDevFiles() throws Exception {
        write("local", "");
        Files.writeString(directory.resolve(".env"), "APP_DEV_MOCK_MAIL=true\n");
        try (var context = start("production", Map.of("APP_JWT_SECRET", "hosted-private-secret",
                "APP_CORS_ALLOWED_ORIGINS", "https://frontend.example.test"))) {
            var env = context.getEnvironment();
            assertThat(env.getProperty("PROFILE_CANARY")).isNull();
            assertThat(env.getProperty("app.dev.mock-mail", Boolean.class)).isFalse();
            assertThat(env.getProperty("app.jwt.secret")).isEqualTo("hosted-private-secret");
        }
    }

    @Test void missingDevFileUsesDisposableLocalDefaults() {
        try (var context = start("local", Map.of())) {
            assertThat(context.getEnvironment().getProperty("app.environment")).isEqualTo("local");
            assertThat(context.getEnvironment().getProperty("app.dev.mock-mail", Boolean.class)).isTrue();
            assertThat(context.getEnvironment().getProperty("app.jwt.secret")).startsWith("uitmerch-disposable-");
        }
    }

    @Test void profileSelectionUsesProcessEnvironment() throws Exception {
        write("local", "");
        try (var context = start("", Map.of("SPRING_PROFILES_ACTIVE", "local"))) {
            assertThat(context.getEnvironment().getActiveProfiles()).containsExactly("local");
            assertThat(context.getEnvironment().getProperty("PROFILE_CANARY")).isEqualTo("local");
        }
    }

    @Test void conflictingAndMisspelledProfilesFailBeforeBeans() {
        for (String profile : List.of("", "default", "dev", "staging", "prod", "local,production", "local,docker", "test,staging", "prodution")) {
            assertThatThrownBy(() -> start(profile, Map.of()))
                    .hasStackTraceContaining("Select exactly one environment profile");
        }
    }

    @Test void disablingDotenvDoesNotBypassProfileSelection() {
        assertThatThrownBy(() -> start("", Map.of(), "--uitmerch.dotenv.enabled=false"))
                .hasStackTraceContaining("Select exactly one environment profile");
    }

    @Test void testProfileRequiresTestConfiguration() {
        assertThatThrownBy(() -> start("test", Map.of(), "--uitmerch.test.enabled=false"))
                .hasStackTraceContaining("reserved for automated tests");
    }

    @Test void dotenvCannotChangeProfileOrImportOtherConfiguration() throws Exception {
        for (String key : List.of("SPRING_PROFILES_ACTIVE", "spring.profiles.include", "SPRING_CONFIG_IMPORT")) {
            write("local", key + "=production\n");
            assertThatThrownBy(() -> start("local", Map.of()))
                    .hasStackTraceContaining("Select Spring profiles/configuration outside");
        }
    }

    @Test void productionAndTestsNeverReadDotenvFiles() throws Exception {
        for (String profile : List.of("production", "docker", "test")) {
            write(profile, "APP_DEV_MOCK_MAIL=true\n");
            try (var context = start(profile, Map.of("APP_JWT_SECRET", "private-production-test-key-long-enough",
                    "APP_CORS_ALLOWED_ORIGINS", "https://frontend.example.test"))) {
                assertThat(context.getEnvironment().getProperty("PROFILE_CANARY")).isNull();
            }
        }
    }

    @Test void malformedDotenvFailsWithoutLeakingTheSourceLine() throws Exception {
        Files.writeString(directory.resolve(".env.local"), "invalid secret-canary-line\n");
        assertThatThrownBy(() -> start("local", Map.of()))
                .hasStackTraceContaining("Cannot read .env.local")
                .hasMessageNotContaining("secret-canary-line")
                .hasNoCause();
    }

    @ParameterizedTest
    @CsvSource({"local,true", "docker,false", "production,false"})
    void explicitConsoleConfigurationOverridesDevtoolsDefaults(String profile, boolean consoleEnabled) throws Exception {
        write(profile.equals("prod") ? "production" : profile, "");
        var app = new SpringApplication(EmptyApplication.class);
        // DevTools appends these defaults after config data loads, before run-listener safety checks.
        app.addListeners((ApplicationListener<ApplicationEnvironmentPreparedEvent>) event ->
                event.getEnvironment().getPropertySources().addLast(new MapPropertySource("devtools",
                        Map.of("spring.h2.console.enabled", true))));
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setRegisterShutdownHook(false);
        try (var context = app.run("--spring.config.location=file:src/main/resources/application.yaml",
                "--spring.profiles.active=" + profile, "--uitmerch.dotenv.enabled=true",
                "--uitmerch.test.enabled=true",
                "--uitmerch.dotenv.directory=" + directory, "--logging.level.root=OFF",
                "--app.jwt.secret=private-production-test-key-long-enough",
                "--app.cors.allowed-origins=https://frontend.example.test")) {
            assertThat(context.getEnvironment().getProperty("spring.h2.console.enabled", Boolean.class))
                    .isEqualTo(consoleEnabled);
        }
    }

    @Test void stagingStillRejectsExplicitDotenvConsoleOptIn() throws Exception {
        assertThatThrownBy(() -> start("production", Map.of(
                "APP_JWT_SECRET", "private-production-test-key-long-enough",
                "APP_CORS_ALLOWED_ORIGINS", "https://frontend.example.test",
                "SPRING_H2_CONSOLE_ENABLED", "true")))
                .hasStackTraceContaining("Deployed environments cannot enable the H2 console");
    }

    @Configuration(proxyBeanMethods = false)
    static class EmptyApplication {}
}
