package com.uitmerch.backend.features;

import com.uitmerch.backend.ai.service.MerchEmbeddingService;
import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.dto.LoginRequest;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.auth.service.AuthService;
import com.uitmerch.backend.common.enums.*;
import com.uitmerch.backend.common.dto.*;
import com.uitmerch.backend.common.email.EmailService;
import com.uitmerch.backend.background.*;
import com.uitmerch.backend.common.exception.AppException;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.merch.repository.MerchItemRepository;
import com.uitmerch.backend.merch.service.MerchService;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.util.*;

@SpringBootTest(properties = {"app.jwt.secret=uitmerch-disposable-feature-test-secret-2026", "app.delivery.enabled=false"})
@ActiveProfiles("test") @AutoConfigureMockMvc
abstract class BackendFeatureTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("UITMERCH_TEST_DATABASE_URL"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "uitmerch_test_only");
    }
    @Autowired UserRepository users;
    @Autowired AuthService auth;
    @Autowired PasswordEncoder passwords;
    @Autowired MerchItemRepository merch;
    @Autowired MerchService merchandise;
    @Autowired OrganizationRepository organizations;
    @Autowired BackgroundJobRepository jobs;
    @Autowired BackgroundJobDispatcher dispatcher;
    @Autowired TransactionTemplate tx;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @MockitoBean(name = "mailTransport") EmailService transport;
    @MockitoBean MerchEmbeddingService embeddings;

    @BeforeEach void clearQueuedJobs() { jobs.deleteAll(); }
    User user(UserRole role) {
        return users.save(User.builder().email(UUID.randomUUID() + "@uit.edu.vn").fullName("Feature User")
            .passwordHash(passwords.encode("Password1")).role(role).isVerified(true).build());
    }
    @Autowired com.uitmerch.backend.organization.repository.OrganizationMemberRepository organizationMembers;
    Organization organization() {
        User owner = user(UserRole.ORGANIZER);
        return ownedOrganization(Organization.builder().ownerId(owner.getId()).name("Feature " + UUID.randomUUID())
            .status(OrganizationStatus.ACTIVE).build());
    }
    /** Saves an organization the way the service does: together with its OWNER member (owner_id = the OWNER). */
    Organization ownedOrganization(Organization org) {
        Organization saved = organizations.save(org);
        organizationMembers.save(new com.uitmerch.backend.organization.entity.OrganizationMember(saved.getId(), saved.getOwnerId(),
            com.uitmerch.backend.organization.entity.OrganizationMemberRole.OWNER));
        return saved;
    }
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    /** Moves an organization to {@code status} directly: no state machine, no history row, the way fixtures need. */
    Organization withStatus(Organization org, OrganizationStatus status) { return withStatus(org, status, null); }
    Organization withStatus(Organization org, OrganizationStatus status, String reason) {
        jdbc.update("UPDATE organizations SET status = ?::organization_status, status_reason = ?, status_changed_at = now(), version = version + 1 WHERE id = ?",
            status.name(), reason, org.getId());
        return organizations.findById(org.getId()).orElseThrow();
    }
    MerchItem product(Organization org, int stock) {
        return merch.save(MerchItem.builder().orgId(org.getId()).name("Product " + UUID.randomUUID())
            .stock(stock).price(new BigDecimal("100000")).status(MerchItemStatus.PUBLISHED).build());
    }
    String token(User user) {
        LoginRequest login = new LoginRequest(user.getEmail(), "Password1");
        return auth.login(login).token();
    }
    void drain() {
        for (int i = 0; i < 200; i++) if (!dispatcher.dispatchNext()) return;
        throw new AssertionError("Job queue did not drain");
    }
    List<Boolean> parallel(int count, Runnable operation) throws Exception {
        try (var executor = Executors.newFixedThreadPool(count)) {
            var start = new CountDownLatch(1);
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) futures.add(executor.submit(() -> {
                start.await();
                try { operation.run(); return true; }
                catch (AppException expected) { return false; }
            }));
            start.countDown(); List<Boolean> results = new ArrayList<>();
            for (var future : futures) results.add(future.get(20, TimeUnit.SECONDS));
            return results;
        }
    }
}
