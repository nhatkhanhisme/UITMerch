package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.organization.dto.CreateOrganizationRequest;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.service.OrganizationService;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** P2 D: at most 5 owned live organizations, 1 PENDING and 5 submissions per rolling day, for create and resubmit. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationQuotaFeatureTest extends BackendFeatureTest {
    @Autowired OrganizationService service;

    private final String unique = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private int seq;
    private String next() { return "Quota " + unique + " " + (++seq); }

    private Organization owned(User owner, OrganizationStatus status) {
        Organization org = ownedOrganization(Organization.builder().ownerId(owner.getId()).name(next()).status(OrganizationStatus.PENDING).build());
        return status == OrganizationStatus.PENDING ? org : withStatus(org, status, status == OrganizationStatus.ACTIVE ? null : "r");
    }

    private com.uitmerch.backend.organization.dto.OrganizationManageResponse create(User owner) {
        return service.createOrganization(owner.getId(), new CreateOrganizationRequest(next(), null, null, null, null));
    }

    private void resubmit(User owner, Organization org) { service.resubmit(owner.getId(), org.getId()); }

    @Test void aSixthLiveOrganizationIsRefusedButRejectedAndArchivedOnesDoNotCount() {
        User owner = user(UserRole.ORGANIZER);
        for (int i = 0; i < 3; i++) owned(owner, OrganizationStatus.ACTIVE);
        owned(owner, OrganizationStatus.SUSPENDED);
        owned(owner, OrganizationStatus.REJECTED);
        owned(owner, OrganizationStatus.ARCHIVED);
        var fifth = create(owner); // 4 live + 1 new = 5
        withStatus(organizations.findById(fifth.id()).orElseThrow(), OrganizationStatus.ACTIVE); // frees the PENDING slot
        assertThat(catchThrowable(() -> create(owner))).isInstanceOf(ConflictException.class).hasMessageContaining("5 organizations");
    }

    @Test void onlyOnePendingOrganizationAtATime() {
        User owner = user(UserRole.ORGANIZER);
        create(owner);
        assertThat(catchThrowable(() -> create(owner))).isInstanceOf(ConflictException.class).hasMessageContaining("awaiting review");
        // an ACTIVE one frees the slot
        organizations.findAll().stream().filter(o -> o.getOwnerId().equals(owner.getId())).forEach(o -> withStatus(o, OrganizationStatus.ACTIVE));
        create(owner);
    }

    @Test void aMemberWhoIsNotTheOwnerDoesNotUseTheQuota() {
        User manager = user(UserRole.ORGANIZER);
        User other = user(UserRole.ORGANIZER);
        Organization org = owned(other, OrganizationStatus.ACTIVE);
        organizationMembers.save(new com.uitmerch.backend.organization.entity.OrganizationMember(org.getId(), manager.getId(),
            com.uitmerch.backend.organization.entity.OrganizationMemberRole.MANAGER));
        for (int i = 0; i < 4; i++) owned(manager, OrganizationStatus.ACTIVE);
        create(manager);
    }

    @Test void aSixthSubmissionInADayIsRefusedEvenWhenEarlierOnesWereRejected() {
        User owner = user(UserRole.ORGANIZER);
        for (int i = 0; i < 5; i++) {
            var created = create(owner);
            withStatus(organizations.findById(created.id()).orElseThrow(), OrganizationStatus.REJECTED, "r");
        }
        assertThat(catchThrowable(() -> create(owner))).isInstanceOf(ConflictException.class).hasMessageContaining("today");
        // a day later the window has moved on
        jdbc.update("UPDATE organization_status_history SET created_at = created_at - interval '25 hours' WHERE actor_id = ?", owner.getId());
        create(owner);
    }

    @Test void resubmitCountsAsASubmissionAndNeedsAFreePendingSlot() {
        User owner = user(UserRole.ORGANIZER);
        Organization rejected = owned(owner, OrganizationStatus.REJECTED);
        owned(owner, OrganizationStatus.PENDING);
        assertThat(catchThrowable(() -> resubmit(owner, rejected))).isInstanceOf(ConflictException.class).hasMessageContaining("awaiting review");
        assertThat(organizations.findById(rejected.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.REJECTED);
    }

    @Test void resubmitIsRefusedWhenItWouldMakeASixthLiveOrganization() {
        User owner = user(UserRole.ORGANIZER);
        for (int i = 0; i < 5; i++) owned(owner, OrganizationStatus.ACTIVE);
        Organization rejected = owned(owner, OrganizationStatus.REJECTED);
        assertThat(catchThrowable(() -> resubmit(owner, rejected))).isInstanceOf(ConflictException.class).hasMessageContaining("5 organizations");
    }

    @Test void resubmitCountsTowardTheDailyLimit() {
        User owner = user(UserRole.ORGANIZER);
        for (int i = 0; i < 4; i++) {
            var created = create(owner);
            withStatus(organizations.findById(created.id()).orElseThrow(), OrganizationStatus.REJECTED, "r");
        }
        Organization again = organizations.findAll().stream().filter(o -> o.getOwnerId().equals(owner.getId())).findFirst().orElseThrow();
        resubmit(owner, again);                                           // 5th submission today
        withStatus(organizations.findById(again.getId()).orElseThrow(), OrganizationStatus.REJECTED, "r");
        assertThat(catchThrowable(() -> resubmit(owner, again))).isInstanceOf(ConflictException.class).hasMessageContaining("today");
    }

    @Test void grandfatheredOwnerKeepsEverythingButCannotAddMore() {
        User owner = user(UserRole.ORGANIZER);
        for (int i = 0; i < 7; i++) owned(owner, OrganizationStatus.ACTIVE); // above the limit, created before the rule
        assertThat(catchThrowable(() -> create(owner))).isInstanceOf(ConflictException.class);
        assertThat(organizations.findAll().stream().filter(o -> o.getOwnerId().equals(owner.getId())).count()).isEqualTo(7);
    }

    @Test void theRefusalIsA409OnTheHttpRoute() throws Exception {
        User owner = user(UserRole.ORGANIZER);
        create(owner);
        mvc.perform(post("/api/v1/organizations").header("Authorization", "Bearer " + token(owner)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("name", next())))).andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("awaiting review")));
    }

    @Test void parallelCreationsByOneUserNeverExceedTheLimits() throws Exception {
        User owner = user(UserRole.ORGANIZER);
        var results = parallel(8, () -> create(owner));
        assertThat(results.stream().filter(Boolean::booleanValue).count()).isEqualTo(1); // one PENDING slot
        assertThat(organizations.findAll().stream().filter(o -> o.getOwnerId().equals(owner.getId())).count()).isEqualTo(1);
    }

    @Test void parallelCreationsStopAtFiveLiveOrganizations() throws Exception {
        User owner = user(UserRole.ORGANIZER);
        for (int i = 0; i < 4; i++) owned(owner, OrganizationStatus.ACTIVE);
        var results = parallel(6, () -> create(owner));
        assertThat(results.stream().filter(Boolean::booleanValue).count()).isEqualTo(1); // 4 + 1 = 5
    }

    @Test void parallelResubmitsOfDifferentRejectedOrganizationsAllowOnlyOne() throws Exception {
        User owner = user(UserRole.ORGANIZER);
        var rejected = new java.util.ArrayList<Organization>();
        for (int i = 0; i < 4; i++) rejected.add(owned(owner, OrganizationStatus.REJECTED));
        var index = new java.util.concurrent.atomic.AtomicInteger();
        var results = parallel(4, () -> resubmit(owner, rejected.get(index.getAndIncrement() % 4)));
        assertThat(results.stream().filter(Boolean::booleanValue).count()).isEqualTo(1);
    }
}
