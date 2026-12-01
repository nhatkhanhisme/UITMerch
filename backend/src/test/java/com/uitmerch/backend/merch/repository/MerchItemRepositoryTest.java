package com.uitmerch.backend.merch.repository;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.merch.entity.MerchItem;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.cache.test.autoconfigure.AutoConfigureCache;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureCache
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DataJpaTest
@ActiveProfiles("local")
class MerchItemRepositoryTest {

    @Autowired private MerchItemRepository merchItemRepository;
    @Autowired private OrganizationRepository organizationRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private PlatformTransactionManager txManager;

    private UUID orgId;

    @BeforeEach
    void setUp() {
        User owner = userRepository.save(User.builder()
            .email("owner-" + UUID.randomUUID() + "@test.com")
            .passwordHash("hash")
            .fullName("Owner")
            .role(UserRole.ORGANIZER)
            .build());

        Organization org = organizationRepository.save(Organization.builder()
            .ownerId(owner.getId())
            .name("Test Org")
            .status(OrganizationStatus.ACTIVE)
            .build());

        orgId = org.getId();
    }

    private MerchItem savedMerch(int stock, MerchItemStatus status) {
        return merchItemRepository.save(MerchItem.builder()
            .orgId(orgId)
            .name("Item " + UUID.randomUUID())
            .price(BigDecimal.valueOf(50_000))
            .stock(stock)
            .status(status)
            .build());
    }

    // ── deductStock ──────────────────────────────────────────────────────

    @Test
    void deductStock_sufficientStock_returnsOneAndDeducts() {
        MerchItem item = savedMerch(10, MerchItemStatus.PUBLISHED);

        int updated = merchItemRepository.deductStock(item.getId(), 3);

        assertThat(updated).isEqualTo(1);
        assertThat(merchItemRepository.findById(item.getId()).get().getStock()).isEqualTo(7);
    }

    @Test
    void deductStock_insufficientStock_returnsZeroAndLeavesSame() {
        MerchItem item = savedMerch(2, MerchItemStatus.PUBLISHED);

        int updated = merchItemRepository.deductStock(item.getId(), 5);

        assertThat(updated).isEqualTo(0);
        assertThat(merchItemRepository.findById(item.getId()).get().getStock()).isEqualTo(2);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void deductStock_concurrent_neverGoesNegative() throws InterruptedException {
        TransactionTemplate tx = new TransactionTemplate(txManager);

        // Commit the merch item in its own transaction so concurrent threads can see it
        UUID itemId = tx.execute(status -> savedMerch(5, MerchItemStatus.PUBLISHED).getId());

        int threads = 10;
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    latch.await();
                    // Each thread uses TransactionTemplate so each deduction is its own committed tx
                    Integer result = tx.execute(s -> merchItemRepository.deductStock(itemId, 1));
                    if (result != null && result == 1) {
                        successes.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }

        latch.countDown();
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.SECONDS);

        int remaining = tx.execute(s -> merchItemRepository.findById(itemId).get().getStock());
        assertThat(successes.get()).isEqualTo(5);
        assertThat(remaining).isEqualTo(0);

        // Manual cleanup — test ran outside the rollback transaction
        tx.execute(s -> { merchItemRepository.deleteById(itemId); return null; });
    }

    // ── restoreStock ─────────────────────────────────────────────────────

    @Test
    void restoreStock_addsQuantityBack() {
        MerchItem item = savedMerch(3, MerchItemStatus.PUBLISHED);

        merchItemRepository.restoreStock(item.getId(), 4);

        assertThat(merchItemRepository.findById(item.getId()).get().getStock()).isEqualTo(7);
    }

    // ── archivePublishedByOrgId ──────────────────────────────────────────

    @Test
    void archivePublishedByOrgId_archivesOnlyPublishedItems() {
        MerchItem published = savedMerch(1, MerchItemStatus.PUBLISHED);
        MerchItem draft     = savedMerch(1, MerchItemStatus.DRAFT);
        MerchItem archived  = savedMerch(1, MerchItemStatus.ARCHIVED);

        int count = merchItemRepository.archivePublishedByOrgId(orgId);

        assertThat(count).isEqualTo(1);
        assertThat(merchItemRepository.findById(published.getId()).get().getStatus()).isEqualTo(MerchItemStatus.ARCHIVED);
        assertThat(merchItemRepository.findById(draft.getId()).get().getStatus()).isEqualTo(MerchItemStatus.DRAFT);
        assertThat(merchItemRepository.findById(archived.getId()).get().getStatus()).isEqualTo(MerchItemStatus.ARCHIVED);
    }
}
