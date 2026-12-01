package com.uitmerch.backend.common.config;

import io.github.cdimascio.dotenv.Dotenv;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Set;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import java.util.Locale;

/** Load optional local dotenv only; Docker and production use runtime configuration. */
public class ProfileDotenvEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    private static final Set<String> PROFILES = Set.of("local", "docker", "test", "production");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String[] active = environment.getActiveProfiles();
        var profiles = Arrays.stream(active).distinct().toList();
        if (profiles.size() != 1 || !PROFILES.contains(profiles.getFirst())) {
            throw new IllegalStateException("Select exactly one environment profile: local, docker, production. Tests use isolated test configuration.");
        }
        if (profiles.getFirst().equals("test")
                && !environment.getProperty("uitmerch.test.enabled", Boolean.class, false)) {
            throw new IllegalStateException("The test profile is reserved for automated tests; use local or docker.");
        }
        if (!environment.getProperty("uitmerch.dotenv.enabled", Boolean.class, true)) return;
        // Compose is self-contained; production uses injected secrets; tests use fixtures.
        if (!profiles.getFirst().equals("local")) return;

        String filename = ".env." + profiles.getFirst();
        Path directory = Path.of(environment.getProperty("uitmerch.dotenv.directory", ".")).toAbsolutePath();
        // Hosted deployments use injected variables. Never fall back to .env or classpath secrets.
        if (!Files.exists(directory.resolve(filename))) return;
        var values = new LinkedHashMap<String, Object>();
        try {
            Dotenv.configure().directory(directory.toString()).filename(filename).load()
                    .entries(Dotenv.Filter.DECLARED_IN_ENV_FILE)
                    .forEach(entry -> values.put(entry.getKey(), entry.getValue()));
        } catch (RuntimeException exception) {
            // Parser exceptions can include the original line, including credentials.
            throw new IllegalStateException("Cannot read " + filename + "; check its dotenv syntax and permissions.");
        }
        // SERVER_PORT relaxed-binds to server.port and would beat application.yaml's PORT-first rule.
        if (values.containsKey("PORT")) values.put("SERVER_PORT", values.get("PORT"));
        var source = new SystemEnvironmentPropertySource("uitmerchProfileDotenv", values);
        for (String key : values.keySet()) {
            String normalized = key.toLowerCase(Locale.ROOT).replace('_', '.').replace('-', '.');
            if (normalized.startsWith("spring.profiles.") || normalized.startsWith("spring.config.")) {
                throw new IllegalStateException("Select Spring profiles/configuration outside " + filename + ", using the command line or process environment.");
            }
        }
        var sources = environment.getPropertySources();
        if (sources.contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)) {
            sources.addAfter(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, source);
        } else {
            sources.addLast(source);
        }
    }

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }
}
