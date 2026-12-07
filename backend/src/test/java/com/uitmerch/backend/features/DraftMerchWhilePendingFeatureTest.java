package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.merch.dto.CreateMerchRequest;
import com.uitmerch.backend.merch.dto.MerchResponse;
import com.uitmerch.backend.merch.dto.UpdateMerchRequest;
import com.uitmerch.backend.organization.entity.Organization;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.context.request.RequestContextHolder;

/** P3 D: a PENDING organization may prepare up to 20 draft merch items; it cannot publish, and nothing is public. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class DraftMerchWhilePendingFeatureTest extends BackendFeatureTest {
    @Value("${app.merch.max-drafts-pending:20}") int cap;

    private CreateMerchRequest draft(String name) { return new CreateMerchRequest(name, null, new BigDecimal("1000"), 1, List.of(), null); }

    /** The membership gate caches per request and MockMvc tests keep one bound to the thread: start each call fresh. */
    private MerchResponse create(Organization org, String name) { RequestContextHolder.resetRequestAttributes(); return merchandise.createMerch(org.getOwnerId(), org.getId(), draft(name)); }

    @Test void aPendingOrganizationCreatesDraftsThatStayHiddenAndAreNotEmbedded() {
        reset(embeddings);
        Organization org = withStatus(organization(), OrganizationStatus.PENDING);
        MerchResponse created = create(org, "Pending draft");
        assertThat(merch.findById(created.id()).orElseThrow().getStatus()).isEqualTo(MerchItemStatus.DRAFT);
        assertThat(merch.findPublicByIds(List.of(created.id()))).isEmpty();
        verify(embeddings, never()).storeAsync(any(), any());
    }

    @Test void aPendingOrganizationCannotPublishButCanEditADraft() {
        Organization org = withStatus(organization(), OrganizationStatus.PENDING);
        MerchResponse created = create(org, "Edit me");
        merchandise.updateMerch(org.getOwnerId(), org.getId(), created.id(), new UpdateMerchRequest("Edited", null, null, null, null, null, null));
        assertThat(merch.findById(created.id()).orElseThrow().getName()).isEqualTo("Edited");
        RequestContextHolder.resetRequestAttributes();
        assertThatThrownBy(() -> merchandise.updateMerch(org.getOwnerId(), org.getId(), created.id(),
            new UpdateMerchRequest(null, null, null, null, null, MerchItemStatus.PUBLISHED, null))).isInstanceOf(ValidationException.class);
        assertThat(merch.findById(created.id()).orElseThrow().getStatus()).isEqualTo(MerchItemStatus.DRAFT);
    }

    @Test void theTwentyFirstDraftIsRefusedAndArchivedOnesDoNotCount() {
        Organization org = withStatus(organization(), OrganizationStatus.PENDING);
        List<MerchResponse> made = new java.util.ArrayList<>();
        for (int i = 0; i < cap; i++) made.add(create(org, "Draft " + i));
        assertThatThrownBy(() -> create(org, "One too many")).isInstanceOf(ConflictException.class);
        merchandise.deleteMerch(org.getOwnerId(), org.getId(), made.get(0).id());
        assertThat(create(org, "Takes the freed slot")).isNotNull();
    }

    @ParameterizedTest @EnumSource(value = OrganizationStatus.class, names = {"REJECTED", "SUSPENDED", "ARCHIVED"})
    void anOrganizationThatCannotSellCannotStartOrEditDrafts(OrganizationStatus status) {
        Organization active = organization();
        MerchResponse existing = create(active, "Made while active");
        Organization org = withStatus(active, status, "reason");
        assertThatThrownBy(() -> create(org, "New draft")).isInstanceOf(ValidationException.class);
        RequestContextHolder.resetRequestAttributes();
        assertThatThrownBy(() -> merchandise.updateMerch(org.getOwnerId(), org.getId(), existing.id(),
            new UpdateMerchRequest("Renamed", null, null, null, null, null, null))).isInstanceOf(ValidationException.class);
    }

    @Test void anActiveOrganizationIsNotCapped() {
        Organization org = organization();
        for (int i = 0; i < cap + 1; i++) create(org, "Active draft " + i);
        assertThat(merch.countByOrgIdAndStatus(org.getId(), MerchItemStatus.DRAFT)).isEqualTo(cap + 1);
    }

    @Test void twoParallelCreatesAtTheLimitLetOnlyOneThrough() throws Exception {
        Organization org = withStatus(organization(), OrganizationStatus.PENDING);
        for (int i = 0; i < cap - 1; i++) create(org, "Seed " + i);
        List<Boolean> results = parallel(2, () -> create(org, "Race " + UUID.randomUUID()));
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(merch.countByOrgIdAndStatus(org.getId(), MerchItemStatus.DRAFT)).isEqualTo(cap);
    }

    @Test void theStatusesThatAllowDraftsAreExactlyPendingAndActive() {
        assertThat(EnumSet.allOf(OrganizationStatus.class).stream().filter(OrganizationStatus::allowsDraftCatalog).toList())
            .containsExactlyInAnyOrder(OrganizationStatus.PENDING, OrganizationStatus.ACTIVE);
    }

    @Autowired com.uitmerch.backend.organization.service.AdminOrgService adminOrganizations;

    private void publish(Organization org, UUID merchId) {
        RequestContextHolder.resetRequestAttributes();
        merchandise.updateMerch(org.getOwnerId(), org.getId(), merchId, new UpdateMerchRequest(null, null, null, null, null, MerchItemStatus.PUBLISHED, null));
    }

    @Test void aDraftPreparedWhilePendingIsEmbeddedWhenItsOwnerPublishesAfterApproval() {
        Organization org = withStatus(organization(), OrganizationStatus.PENDING);
        MerchResponse created = create(org, "Prepared early");
        reset(embeddings);
        adminOrganizations.approve(user(UserRole.ADMIN).getId(), org.getId());
        verify(embeddings, never()).storeAsync(any(), any());
        publish(org, created.id());
        verify(embeddings).storeAsync(eq(created.id()), any());
    }

    @Test void aPublishedItemEditedWhileSuspendedIsStillEmbeddedSoReactivationLeavesNoStaleVector() {
        Organization org = organization();
        MerchResponse created = create(org, "Live product");
        publish(org, created.id());
        Organization suspended = withStatus(org, OrganizationStatus.SUSPENDED, "review");
        reset(embeddings);
        RequestContextHolder.resetRequestAttributes();
        merchandise.updateMerch(suspended.getOwnerId(), suspended.getId(), created.id(), new UpdateMerchRequest("Renamed while suspended", null, null, null, null, null, null));
        verify(embeddings).storeAsync(eq(created.id()), any());
    }

    @Test void theOnlyWayToPublishNeedsAnActiveOrganization() {
        for (OrganizationStatus status : EnumSet.of(OrganizationStatus.PENDING, OrganizationStatus.REJECTED, OrganizationStatus.SUSPENDED, OrganizationStatus.ARCHIVED)) {
            Organization active = organization();
            MerchResponse created = create(active, "Cannot publish in " + status);
            Organization org = withStatus(active, status, "reason");
            assertThatThrownBy(() -> publish(org, created.id())).isInstanceOf(ValidationException.class);
            assertThat(merch.findById(created.id()).orElseThrow().getStatus()).isNotEqualTo(MerchItemStatus.PUBLISHED);
        }
    }
}
