package com.uitmerch.backend.regression;

import com.uitmerch.backend.BackendApplication;
import com.uitmerch.backend.common.email.DevEmailService;
import com.uitmerch.backend.common.email.JavaMailEmailService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationListener;

import static org.assertj.core.api.Assertions.assertThat;

/** Full HTTP startup against the disposable PostgreSQL harness; never uses deployed credentials. */
@EnabledIfEnvironmentVariable(named = "UITMERCH_TEST_DATABASE_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:.*")
@ExtendWith(OutputCaptureExtension.class)
class ProfileStartupIntegrationTest {
    @TempDir Path directory;

    @ParameterizedTest
    @ValueSource(strings = {"local", "docker", "production"})
    @Timeout(90)
    void applicationStartsAndServesRequestsForEveryProfile(String profile, CapturedOutput output) throws Exception {
        String file = profile;
        boolean mock = file.equals("local") || file.equals("docker");
        String deployment = profile;
        Files.writeString(directory.resolve(".env." + file), """
                APP_ENVIRONMENT=%s
                APP_JWT_SECRET=private-startup-fixture-signing-key-long-enough-for-hs256
                APP_CORS_ALLOWED_ORIGINS=https://frontend.example.test
                APP_AUTH_COOKIE_SECURE=true
                APP_DEV_MOCK_MAIL=%s
                SPRING_DATASOURCE_URL=%s
                SPRING_DATASOURCE_USERNAME=postgres
                SPRING_DATASOURCE_PASSWORD=uitmerch_test_only
                MAIL_USERNAME=fixture@example.test
                MAIL_PASSWORD=fixture
                SUPABASE_STORAGE_ENDPOINT=http://127.0.0.1:9
                SUPABASE_STORAGE_REGION=us-east-1
                SUPABASE_STORAGE_S3_ACCESS_KEY_ID=fixture
                SUPABASE_STORAGE_S3_SECRET_KEY=fixture
                SUPABASE_PROJECT_URL=http://127.0.0.1:9
                GEMINI_API_KEYS=
                GEMINI_API_KEY=
                """.formatted(deployment, mock, System.getenv("UITMERCH_TEST_DATABASE_URL")));
        var args = new ArrayList<>(List.of(
                "--spring.config.location=file:src/main/resources/application.yaml",
                "--uitmerch.dotenv.enabled=true", "--uitmerch.dotenv.directory=" + directory,
                "--server.address=127.0.0.1", "--server.port=0", "--spring.main.lazy-initialization=false",
                "--app.delivery.enabled=false", "--app.campaigns.enabled=false",
                "--app.dev.seed-data=false", "--spring.main.banner-mode=off"));
        args.add("--spring.profiles.active=" + profile);
        args.add("--app.dev.mock-mail=" + mock);
        if (file.equals("local")) {
            // The local profile is H2 create-drop by design; only docker and production use the PostgreSQL harness.
            var kept = Files.readAllLines(directory.resolve(".env." + file)).stream()
                    .filter(line -> !line.startsWith("SPRING_DATASOURCE_")).toList();
            Files.write(directory.resolve(".env." + file), kept);
        }
        for (String line : Files.readAllLines(directory.resolve(".env." + file))) {
            int equals = line.indexOf('=');
            if (equals > 0) args.add("--" + line.substring(0, equals).toLowerCase(Locale.ROOT).replace('_', '.') + line.substring(equals));
        }
        args.add("--app.jwt.secret=private-startup-fixture-signing-key-long-enough-for-hs256");
        args.add("--app.cors.allowed-origins=https://frontend.example.test");
        args.add("--app.storage.endpoint=http://127.0.0.1:9");
        args.add("--app.storage.region=us-east-1");
        args.add("--app.storage.access-key=fixture");
        args.add("--app.storage.secret-key=fixture");
        args.add("--app.storage.public-url=http://127.0.0.1:9");
        args.add("--spring.mail.username=fixture@example.test");
        args.add("--spring.mail.password=fixture");
        var application = new SpringApplication(BackendApplication.class);
        application.setRegisterShutdownHook(false);
        // Remember how much output existed when startup finished; warnings are only judged up to that point.
        var startupEnd = new AtomicInteger(-1);
        application.addListeners((ApplicationListener<ApplicationReadyEvent>) event -> startupEnd.set(output.getAll().length()));
        try (var context = application.run(args.toArray(String[]::new));
             var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            assertThat(context.getBean("mailTransport")).isInstanceOf(mock ? DevEmailService.class : JavaMailEmailService.class);
            int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/public/events?size=1"))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("HTTP startup for profile '%s'", profile).isEqualTo(200);
        }
        String logs = output.getAll().replaceAll("\\u001B\\[[;\\d]*m", "");
        assertThat(logs).as("startup and shutdown logs for profile '%s'", profile)
                .doesNotContain("is not recording statistics", " ERROR ", "\"level\":\"ERROR\"", "Application run failed");
        assertThat(startupEnd.get()).as("ApplicationReadyEvent was published for profile '%s'", profile).isNotNegative();
        // Only the startup phase must be free of unexpected warnings: output after ApplicationReadyEvent also holds
        // shutdown noise and anything other threads write to the shared process output.
        String startupLogs = output.getAll().substring(0, startupEnd.get()).replaceAll("\\u001B\\[[;\\d]*m", "");
        var warningLines = startupLogs.lines().filter(line -> line.contains(" WARN ") || line.contains("\"level\":\"WARN\""))
                .toList();
        if (mock) {
            assertThat(warningLines).as("startup warnings for profile '%s'", profile).isEmpty();
        } else {
            // AI credentials are intentionally absent in this isolated fixture; keep the actionable warning.
            assertThat(warningLines).hasSize(1);
            assertThat(warningLines.getFirst()).contains("GeminiKeyRotator: no API keys configured");
        }
    }
}
