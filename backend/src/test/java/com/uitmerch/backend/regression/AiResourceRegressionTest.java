package com.uitmerch.backend.regression;

import com.uitmerch.backend.ai.service.*;
import com.uitmerch.backend.merch.service.MerchService;
import com.uitmerch.backend.common.exception.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.data.domain.Page;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import java.net.http.*;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiResourceRegressionTest {
    @Test void providerRequestsUseDeadlinesAndAtMostThreeAttempts() throws Exception {
        var rotator = mock(GeminiKeyRotator.class);
        when(rotator.hasKeys()).thenReturn(true); when(rotator.keyCount()).thenReturn(10);
        when(rotator.currentKey()).thenReturn("test-key"); when(rotator.rotateAndGet()).thenReturn("test-key");
        var http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> limited = mock(HttpResponse.class);
        when(limited.statusCode()).thenReturn(429);
        when(http.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(limited);
        var vision = new GeminiVisionAiService(rotator, new ObjectMapper(), "gemini-3.8-flash");
        ReflectionTestUtils.setField(vision, "httpClient", http);
        assertThatThrownBy(() -> vision.describeImage(new byte[] {1}, "image/png")).isInstanceOf(ValidationException.class);
        var requests = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http, times(3)).send(requests.capture(), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
        for (HttpRequest request : requests.getAllValues()) {
            assertThat(request.timeout().orElseThrow()).isPositive().isLessThanOrEqualTo(Duration.ofSeconds(20));
            assertThat(request.uri().toString()).doesNotContain("test-key");
            assertThat(request.headers().firstValue("x-goog-api-key")).contains("test-key");
        }
    }
    @ParameterizedTest
    @ValueSource(strings = {"gemini-3.8-flash", "gemini-3.5-flash-lite"})
    void visionUsesConfiguredModel(String model) throws Exception {
        var rotator = mock(GeminiKeyRotator.class);
        when(rotator.hasKeys()).thenReturn(true);
        when(rotator.keyCount()).thenReturn(1);
        when(rotator.currentKey()).thenReturn("test-key");
        var http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Áo thun, màu kem\"}]}}]}");
        when(http.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(response);
        var vision = new GeminiVisionAiService(rotator, new ObjectMapper(), model);
        ReflectionTestUtils.setField(vision, "httpClient", http);
        assertThat(vision.describeImage(new byte[] {1}, "image/png")).isEqualTo("Áo thun, màu kem");
        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
        assertThat(request.getValue().uri().toString()).isEqualTo(
            "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent");
    }
    @Test void concurrentSearchLimitRejectsWorkBeforeCallingTheProvider() throws Exception {
        var vision = mock(VisionAiService.class); var embedding = mock(EmbeddingService.class);
        var indexed = mock(MerchEmbeddingService.class); var merch = mock(MerchService.class);
        var entered = new CountDownLatch(2); var release = new CountDownLatch(1);
        when(vision.describeImage(any(), anyString())).thenAnswer(inv -> {
            entered.countDown(); if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test timed out");
            return "shirt";
        });
        when(merch.listPublished(anyString(), isNull(), any())).thenReturn(Page.empty());
        var search = new VisualSearchService(vision, embedding, indexed, merch);
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", output);
        var file = new MockMultipartFile("image", "image.png", "image/png", output.toByteArray());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> search.search(file)); var second = executor.submit(() -> search.search(file));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> search.search(file)).isInstanceOf(RateLimitException.class);
            } finally { release.countDown(); }
            first.get(10, TimeUnit.SECONDS); second.get(10, TimeUnit.SECONDS);
        }
        verify(vision, times(2)).describeImage(any(), anyString());
    }
}
