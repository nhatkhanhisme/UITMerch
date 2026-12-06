package com.uitmerch.backend.regression;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.background.*;
import com.uitmerch.backend.common.email.EmailService;
import com.uitmerch.backend.ai.service.*;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.time.LocalDateTime;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"app.jwt.secret=uitmerch-disposable-regression-test-secret-2026", "app.delivery.enabled=false"})
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "UITMERCH_TEST_DATABASE_URL", matches = "jdbc:postgresql:.*")
class DeliveryRegressionTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("UITMERCH_TEST_DATABASE_URL"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "uitmerch_test_only");
    }
    @Autowired BackgroundJobService jobs;
    @Autowired BackgroundJobRepository repository;
    @Autowired BackgroundJobDispatcher dispatcher;
    @Autowired BackgroundJobClaimService claims;
    @Autowired EmailService mail;
    @Autowired TransactionTemplate transaction;
    @Autowired UserRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired MerchItemRepository products;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean(name = "mailTransport") EmailService transport;
    @MockitoBean EmbeddingService embedding;
    @MockitoBean MerchEmbeddingService merchEmbedding;

    @BeforeEach void clearJobs() { repository.deleteAll(); }
    @Test void rollbackCannotDeliverEmailOrCreateEmbeddingJobs() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            mail.sendOtp("test@uit.edu.vn", "123456");
            jobs.enqueueEmbedding(UUID.randomUUID());
            throw new ValidationException("Rollback");
        })).isInstanceOf(ValidationException.class);
        assertThat(repository.count()).isZero();
        assertThat(dispatcher.dispatchNext()).isFalse();
        verifyNoInteractions(transport, embedding, merchEmbedding);
    }
    @Test void committedJobIsDeliveredAndSensitivePayloadIsRemoved() {
        mail.sendOtp("test@uit.edu.vn", "123456");
        assertThat(repository.count()).isEqualTo(1);
        verifyNoInteractions(transport);
        assertThat(dispatcher.dispatchNext()).isTrue();
        verify(transport).sendOtp("test@uit.edu.vn", "123456");
        var job = repository.findAll().getFirst();
        assertThat(job.getState()).isEqualTo("DONE");
        assertThat(job.getPayload()).isEmpty();
        assertThat(dispatcher.dispatchNext()).isFalse();
    }
    @Test void missingAiCredentialsDeferEmbeddingsWithoutBlockingMailOrConsumingAttempts() {
        UUID productId = UUID.randomUUID();
        jobs.enqueueEmbedding(productId);
        mail.sendOtp("test@uit.edu.vn", "123456");
        var email = claims.claim(false).orElseThrow();
        assertThat(email.getKind()).isEqualTo("EMAIL");
        claims.finish(email.getId(), email.getAttempts(), true);
        assertThat(claims.claim(false)).isEmpty();
        var deferred = repository.findAll().stream().filter(job -> job.getKind().equals("EMBEDDING")).findFirst().orElseThrow();
        assertThat(deferred.getState()).isEqualTo("PENDING");
        assertThat(deferred.getAttempts()).isZero();
        assertThat(deferred.getPayload()).isEqualTo(productId.toString());
        var resumed = claims.claim(true).orElseThrow();
        assertThat(resumed.getId()).isEqualTo(deferred.getId());
        assertThat(resumed.getAttempts()).isEqualTo(1);
    }
    @Test void transportFailureIsRetriedWithPersistentAttemptCount() {
        doThrow(new IllegalStateException("Provider unavailable")).doNothing().when(transport).sendOtp(anyString(), anyString());
        mail.sendOtp("test@uit.edu.vn", "123456"); dispatcher.dispatchNext();
        var job = repository.findAll().getFirst();
        assertThat(job.getState()).isEqualTo("PENDING"); assertThat(job.getAttempts()).isEqualTo(1);
        assertThat(job.getNextAttemptAt()).isAfter(Instant.now());
        job.setNextAttemptAt(Instant.now().minusSeconds(1)); repository.save(job);
        dispatcher.dispatchNext();
        job = repository.findById(job.getId()).orElseThrow();
        assertThat(job.getState()).isEqualTo("DONE"); assertThat(job.getAttempts()).isEqualTo(2);
        verify(transport, times(2)).sendOtp("test@uit.edu.vn", "123456");
    }
    @Test void crashedWorkerLeaseCanBeRecovered() {
        mail.sendOtp("test@uit.edu.vn", "123456");
        var claimed = claims.claim().orElseThrow();
        assertThat(claims.claim()).isEmpty();
        claimed.setNextAttemptAt(Instant.now().minusSeconds(1)); repository.save(claimed);
        assertThat(dispatcher.dispatchNext()).isTrue();
        assertThat(repository.findById(claimed.getId()).orElseThrow().getAttempts()).isEqualTo(2);
        verify(transport).sendOtp("test@uit.edu.vn", "123456");
    }
    @Test void expiredOtpJobsAreDiscarded() {
        mail.sendOtp("test@uit.edu.vn", "123456");
        var job = repository.findAll().getFirst();
        // BaseEntity.createdAt is updatable=false, so age the row with SQL instead of repository.save().
        jdbc.update("UPDATE background_jobs SET created_at = ? WHERE id = ?", LocalDateTime.now().minusSeconds(901), job.getId());
        dispatcher.dispatchNext();
        verifyNoInteractions(transport);
        assertThat(repository.findById(job.getId()).orElseThrow().getState()).isEqualTo("DONE");
    }
    @Test void repeatedFailuresStopAfterFiveAttempts() {
        doThrow(new IllegalStateException("Provider unavailable")).when(transport).sendOtp(anyString(), anyString());
        mail.sendOtp("test@uit.edu.vn", "123456");
        for (int i = 0; i < 5; i++) {
            var job = repository.findAll().getFirst(); job.setNextAttemptAt(Instant.now().minusSeconds(1)); repository.save(job);
            assertThat(dispatcher.dispatchNext()).isTrue();
        }
        var job = repository.findAll().getFirst();
        assertThat(job.getState()).isEqualTo("DEAD"); assertThat(job.getAttempts()).isEqualTo(5); assertThat(job.getPayload()).isEmpty();
        assertThat(dispatcher.dispatchNext()).isFalse();
        verify(transport, times(5)).sendOtp("test@uit.edu.vn", "123456");
    }
    @Test void concurrentWorkersCannotClaimTheSameLiveLease() throws Exception {
        mail.sendOtp("test@uit.edu.vn", "123456");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var first = executor.submit(() -> { start.await(); return claims.claim(); });
            var second = executor.submit(() -> { start.await(); return claims.claim(); });
            start.countDown();
            long claimed = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS))
                .stream().filter(Optional::isPresent).count();
            assertThat(claimed).isEqualTo(1);
        }
    }
    @Test void embeddingJobsRollbackAndUseCurrentCommittedProductText() {
        var user = users.save(User.builder().email(UUID.randomUUID() + "@uit.edu.vn")
            .passwordHash("not-used").fullName("Embedding test").role(UserRole.ORGANIZER).build());
        var org = organizations.save(Organization.builder().ownerId(user.getId())
            .name("Embedding test").status(OrganizationStatus.ACTIVE).build());
        jdbc.update("INSERT INTO organization_members(org_id,user_id,role) VALUES (?,?,'OWNER')", org.getId(), user.getId());
        var item = products.save(MerchItem.builder().orgId(org.getId()).name("Original title")
            .price(BigDecimal.ONE).stock(1).status(MerchItemStatus.PUBLISHED).build());
        var productionQueue = new ProdMerchEmbeddingService(jdbc, jobs);
        assertThatThrownBy(() -> transaction.executeWithoutResult(tx -> {
            productionQueue.storeAsync(item.getId(), "Original title");
            throw new ValidationException("Rollback");
        })).isInstanceOf(ValidationException.class);
        assertThat(repository.count()).isZero();
        productionQueue.storeAsync(item.getId(), "Original title");
        item.setName("Updated title"); item.setDescription("Updated description"); products.save(item);
        float[] vector = new float[768]; vector[0] = 1;
        when(embedding.embed("Updated title Updated description")).thenReturn(vector);
        assertThat(dispatcher.dispatchNext()).isTrue();
        verify(merchEmbedding).store(item.getId(), vector);
        assertThat(repository.findAll().getFirst().getState()).isEqualTo("DONE");
    }
}
