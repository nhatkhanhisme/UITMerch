package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.organization.service.AdminOrgService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The cached popular list must not keep showing merch of an organization that just left ACTIVE. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class PopularMerchCacheFeatureTest extends BackendFeatureTest {
    @Autowired AdminOrgService adminOrganizations;
    @Autowired CacheManager caches;

    /** Calls the public endpoint, which fills the cache. Seed data owns the top 10, so assert on the cache entry itself. */
    private void warm() throws Exception {
        mvc.perform(get("/api/v1/public/merch/popular")).andExpect(status().isOk());
        assertThat(caches.getCache("popular-merch").get("top10")).isNotNull();
    }

    @Test void changingAnOrganizationStatusEvictsThePopularCache() throws Exception {
        var org = organization();
        product(org, 5);
        warm();

        mvc.perform(patch("/api/v1/admin/organizations/" + org.getId() + "/status")
            .header("Authorization", "Bearer " + token(user(UserRole.ADMIN))).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("status", "INACTIVE")))).andExpect(status().isOk());

        assertThat(caches.getCache("popular-merch").get("top10")).isNull();
    }

    @Test void aRolledBackStatusChangeDoesNotEvictTheCache() throws Exception {
        var org = organization();
        product(org, 5);
        warm();

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            adminOrganizations.updateOrganizationStatus(null, org.getId(), OrganizationStatus.INACTIVE);
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(caches.getCache("popular-merch").get("top10")).isNotNull();
        assertThat(organizations.findById(org.getId()).orElseThrow().getStatus()).isEqualTo(OrganizationStatus.ACTIVE);
    }

    @Test void deletingMerchEvictsThePopularCache() throws Exception {
        var org = organization();
        var item = product(org, 5);
        warm();

        merchandise.deleteMerch(org.getOwnerId(), org.getId(), item.getId());

        assertThat(caches.getCache("popular-merch").get("top10")).isNull();
    }
}
