package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.EventStatus;
import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.event.entity.Event;
import com.uitmerch.backend.event.repository.EventRepository;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * THE invariant behind every lifecycle status: only an ACTIVE organization is visible or can sell. Each value
 * other than ACTIVE (including the ones added later in the refactor) must hide the organization everywhere.
 * Run for every enum value so a new status cannot slip through unhidden.
 */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrganizationNotActiveInvariantFeatureTest extends BackendFeatureTest {
    @Autowired EventRepository events;

    @Test void controlAnActiveOrganizationIsVisibleEverywhereTheOthersAreHidden() throws Exception {
        var org = organization();
        var product = product(org, 5);
        mvc.perform(get("/api/v1/public/merch").param("keyword", product.getName())).andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(1)));
        mvc.perform(get("/api/v1/public/merch/" + product.getId())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/public/organizations/" + org.getId())).andExpect(status().isOk());
    }

    @ParameterizedTest
    @EnumSource(value = OrganizationStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
    void everyStatusOtherThanActiveHidesTheOrganizationAndStopsSales(OrganizationStatus hidden) throws Exception {
        var org = organization();
        var product = product(org, 5);
        var event = events.save(Event.builder().orgId(org.getId()).title("Event " + product.getId()).status(EventStatus.PUBLISHED).build());
        var customer = user(UserRole.CUSTOMER);
        String auth = "Bearer " + token(customer);
        // A line added while the organization was still ACTIVE.
        mvc.perform(post("/api/v1/customer/cart/items").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("merchId", product.getId(), "quantity", 1)))).andExpect(status().isCreated());

        withStatus(org, hidden);

        // Public catalog: listing, search, detail, popular.
        mvc.perform(get("/api/v1/public/merch").param("keyword", product.getName())).andExpect(status().isOk()).andExpect(jsonPath("$.data", hasSize(0)));
        mvc.perform(get("/api/v1/public/merch/" + product.getId())).andExpect(status().isNotFound());
        assertThat(merch.findAllByStatus(MerchItemStatus.PUBLISHED, PageRequest.of(0, 5000)).getContent())
            .extracting(m -> m.getId()).doesNotContain(product.getId());
        mvc.perform(get("/api/v1/public/organizations/" + org.getId() + "/merch")).andExpect(jsonPath("$.data", hasSize(0)));
        // Events.
        mvc.perform(get("/api/v1/public/events/" + event.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/events").param("size", "1000")).andExpect(status().isOk())
            .andExpect(content().string(not(containsString(event.getId().toString()))));
        mvc.perform(get("/api/v1/public/organizations/" + org.getId() + "/events")).andExpect(jsonPath("$.data", hasSize(0)));
        // The organization itself.
        mvc.perform(get("/api/v1/public/organizations/" + org.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/organizations").param("size", "1000")).andExpect(status().isOk())
            .andExpect(content().string(not(containsString(org.getId().toString()))));
        // Nothing can be bought, saved, followed or subscribed to.
        mvc.perform(post("/api/v1/customer/cart/items").header("Authorization", "Bearer " + token(user(UserRole.CUSTOMER))).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("merchId", product.getId(), "quantity", 1)))).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/customer/wishlist/" + product.getId()).header("Authorization", auth)).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/customer/following/" + org.getId()).header("Authorization", auth)).andExpect(status().is4xxClientError());
        mvc.perform(post("/api/v1/customer/restock-subscriptions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("merchId", product.getId(), "emailEnabled", true)))).andExpect(status().is4xxClientError());
        // The old cart line cannot be checked out and the stock is untouched.
        mvc.perform(post("/api/v1/customer/cart/checkout").header("Authorization", auth)).andExpect(status().is4xxClientError());
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(5);
    }
}
