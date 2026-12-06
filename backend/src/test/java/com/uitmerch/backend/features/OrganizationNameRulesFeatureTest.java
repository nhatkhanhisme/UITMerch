package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.organization.repository.OrganizationStatusHistoryRepository;
import com.uitmerch.backend.organization.service.AdminOrgService;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** One ACTIVE or SUSPENDED organization per normalized name; PENDING, REJECTED and ARCHIVED ones do not take it. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationNameRulesFeatureTest extends BackendFeatureTest {
    @Autowired AdminOrgService adminOrganizations;
    @Autowired OrganizationStatusHistoryRepository history;

    private String unique = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private String name(String text) { return text + " " + unique; }

    private Organization named(String name, OrganizationStatus status) {
        var owner = user(UserRole.ORGANIZER);
        var org = ownedOrganization(Organization.builder().ownerId(owner.getId()).name(name).status(OrganizationStatus.PENDING).build());
        return status == OrganizationStatus.PENDING ? org : withStatus(org, status, status == OrganizationStatus.ACTIVE ? null : "r");
    }

    private int create(String name) throws Exception {
        return mvc.perform(post("/api/v1/organizations").header("Authorization", "Bearer " + token(user(UserRole.ORGANIZER)))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("name", name)))).andReturn().getResponse().getStatus();
    }

    @Test void creatingWithTheNameOfALiveOrganizationIsA409EvenWithOtherDiacriticsCaseOrSpaces() throws Exception {
        named(name("Câu Lạc Bộ Đồ Họa"), OrganizationStatus.ACTIVE);
        named(name("Võ Thuật"), OrganizationStatus.SUSPENDED);
        assertThat(create(name("cau lac bo do hoa"))).isEqualTo(409);
        assertThat(create(name("CÂU  LẠC BỘ  ĐỒ HỌA"))).isEqualTo(409);
        assertThat(create(name("vo thuat"))).isEqualTo(409);
    }

    @Test void pendingRejectedAndArchivedOrganizationsDoNotTakeTheName() throws Exception {
        named(name("Tên Chờ Duyệt"), OrganizationStatus.PENDING);
        named(name("Tên Bị Từ Chối"), OrganizationStatus.REJECTED);
        named(name("Tên Đã Lưu Trữ"), OrganizationStatus.ARCHIVED);
        assertThat(create(name("ten cho duyet"))).isEqualTo(201);
        assertThat(create(name("ten bi tu choi"))).isEqualTo(201);
        assertThat(create(name("ten da luu tru"))).isEqualTo(201);
    }

    @Test void resubmittingWithATakenNameIsA409AndKeepsTheOrganizationRejected() throws Exception {
        Organization rejected = named(name("Tên Cũ"), OrganizationStatus.REJECTED);
        named(name("ten cu"), OrganizationStatus.ACTIVE); // took the name while it was rejected
        mvc.perform(post("/api/v1/organizations/" + rejected.getId() + "/resubmit")
            .header("Authorization", "Bearer " + token(users.findById(rejected.getOwnerId()).orElseThrow()))).andExpect(status().isConflict());
        assertThat(organizations.findById(rejected.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.REJECTED);
        assertThat(history.findByOrgIdOrderByCreatedAtAsc(rejected.getId())).isEmpty();
    }

    @Test void renamingToALiveNameIsA409ButRenamingToAPendingNameOrToItsOwnVariantIsFine() throws Exception {
        named(name("Đội Văn Nghệ"), OrganizationStatus.ACTIVE);
        named(name("Đội Bóng"), OrganizationStatus.PENDING);
        Organization mine = named(name("Tên Của Tôi"), OrganizationStatus.ACTIVE);
        String auth = "Bearer " + token(users.findById(mine.getOwnerId()).orElseThrow());
        var rename = (java.util.function.Function<String, Integer>) value -> {
            try {
                return mvc.perform(patch("/api/v1/organizations/" + mine.getId()).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("name", value)))).andReturn().getResponse().getStatus();
            } catch (Exception e) { throw new IllegalStateException(e); }
        };
        assertThat(rename.apply(name("doi van nghe"))).isEqualTo(409);
        assertThat(rename.apply(name("doi bong"))).isEqualTo(200);        // a PENDING organization does not hold the name
        assertThat(rename.apply(name("TÊN CỦA TÔI"))).isEqualTo(200);     // same name, other case: it is itself
        assertThat(organizations.findById(mine.getId()).orElseThrow().getName()).isEqualTo(name("TÊN CỦA TÔI"));
    }

    @Test void approvingAPendingOrganizationWhoseNameWasTakenIsA409AndChangesNothing() {
        named(name("Tên Đã Có"), OrganizationStatus.ACTIVE);
        Organization pending = named(name("ten da co"), OrganizationStatus.PENDING);
        var admin = user(UserRole.ADMIN);
        var failure = org.assertj.core.api.Assertions.catchThrowable(() -> adminOrganizations.approve(admin.getId(), pending.getId()));
        assertThat(failure).isInstanceOf(com.uitmerch.backend.common.exception.ConflictException.class).hasMessageContaining("name");
        assertThat(organizations.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.PENDING);
        assertThat(history.findByOrgIdOrderByCreatedAtAsc(pending.getId())).isEmpty();
    }

    @Test void twoPendingOrganizationsWithTheSameNameCannotBothBeApproved() throws Exception {
        Organization first = named(name("Cùng Tên"), OrganizationStatus.PENDING);
        Organization second = named(name("cung ten"), OrganizationStatus.PENDING);
        var admin = user(UserRole.ADMIN);
        var results = new java.util.ArrayList<>(parallel(2, () -> {
            // each thread approves a different one of the two; the unique index lets exactly one commit
            adminOrganizations.approve(admin.getId(), Thread.currentThread().getName().endsWith("1") ? first.getId() : second.getId());
        }));
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(organizations.findById(first.getId()).orElseThrow().getStatus() == OrganizationStatus.ACTIVE
            ^ organizations.findById(second.getId()).orElseThrow().getStatus() == OrganizationStatus.ACTIVE).isTrue();
    }
}
