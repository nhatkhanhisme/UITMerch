package com.uitmerch.backend.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.uitmerch.backend.common.exception.ValidationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@Profile("!(local | docker | test)")
public class GeminiVisionAiService implements VisionAiService {

    private static final String PROMPT =
        "Mô tả ngắn gọn sản phẩm trong ảnh: tên sản phẩm, màu sắc, loại hàng. Tối đa 20 từ bằng tiếng Việt.";

    private final GeminiKeyRotator rotator;
    private final ObjectMapper objectMapper;
    private final URI endpoint;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).build();

    public GeminiVisionAiService(GeminiKeyRotator rotator, ObjectMapper objectMapper,
            @Value("${app.ai.model:gemini-3.5-flash-lite}") String model) {
        this.rotator = rotator;
        this.objectMapper = objectMapper;
        if (model == null || !model.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) {
            throw new IllegalArgumentException("app.ai.model must be a Gemini model identifier.");
        }
        this.endpoint = URI.create("https://generativelanguage.googleapis.com/v1beta/models/"
            + model + ":generateContent");
    }

    @Override
    public String describeImage(byte[] imageBytes, String mimeType) {
        if (!rotator.hasKeys()) {
            throw new ValidationException("GEMINI_API_KEY not configured. Please set GEMINI_API_KEY or GEMINI_API_KEYS.");
        }
        try {
            String base64 = Base64.getEncoder().encodeToString(imageBytes);
            String requestBody = objectMapper.writeValueAsString(Map.of(
                "contents", List.of(Map.of(
                    "parts", List.of(
                        Map.of("inlineData", Map.of("mimeType", mimeType, "data", base64)),
                        Map.of("text", PROMPT)
                    )
                ))
            ));

            HttpResponse<String> response = callWithRotation(requestBody);

            JsonNode root = objectMapper.readTree(response.body());
            String description = root.at("/candidates/0/content/parts/0/text").asText("").trim();
            if (description.isEmpty() || description.length() > 2000) {
                throw new ValidationException("Vision service returned no usable description.");
            }
            return description;

        } catch (ValidationException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("Gemini Vision request failed: {}", e.getClass().getSimpleName());
            throw new ValidationException("Vision service unavailable. Please try again later.");
        }
    }

    private HttpResponse<String> callWithRotation(String requestBody) throws Exception {
        int attempts = Math.min(rotator.keyCount(), 3);
        java.time.Instant deadline = java.time.Instant.now().plusSeconds(20);
        for (int i = 0; i < attempts; i++) {
            java.time.Duration remaining = java.time.Duration.between(java.time.Instant.now(), deadline);
            if (remaining.isNegative() || remaining.isZero()) throw new ValidationException("AI service timed out.");
            String key = (i == 0) ? rotator.currentKey() : rotator.rotateAndGet();
            HttpRequest request = HttpRequest.newBuilder()
                .uri(endpoint)
                .timeout(remaining)
                .header("x-goog-api-key", key)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 403) {
                rotator.markCurrentBad();
                log.warn("Gemini Vision HTTP 403 on attempt {}/{} — key revoked, rotating", i + 1, attempts);
                continue;
            }
            if (response.statusCode() == 429) {
                log.warn("Gemini Vision HTTP 429 on attempt {}/{} — rate limited, rotating", i + 1, attempts);
                continue;
            }
            if (response.statusCode() != 200) {
                log.warn("Gemini Vision API error: HTTP {}", response.statusCode());
                throw new ValidationException("Vision API returned HTTP " + response.statusCode());
            }
            return response;
        }
        throw new ValidationException("All Gemini API keys are rate-limited (429). Try again later.");
    }
}
