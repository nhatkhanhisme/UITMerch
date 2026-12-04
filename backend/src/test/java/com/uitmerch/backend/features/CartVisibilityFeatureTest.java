package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A cart only ever buys what is publicly on sale; a line that stops being so is flagged, not sold. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class CartVisibilityFeatureTest extends BackendFeatureTest {
    private void add(String auth, UUID merchId, int status) throws Exception {
        mvc.perform(post("/api/v1/customer/cart/items").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("merchId", merchId, "quantity", 1)))).andExpect(status().is(status));
    }

    @Test void merchThatIsNotPubliclyVisibleCannotBeAddedToACart() throws Exception {
        String auth = "Bearer " + token(user(UserRole.CUSTOMER));
        var activeOrg = organization();
        var draft = product(activeOrg, 5);
        draft.setStatus(MerchItemStatus.DRAFT);
        merch.saveAndFlush(draft);
        var suspendedOrg = organization();
        var onSale = product(suspendedOrg, 5);
        withStatus(suspendedOrg, OrganizationStatus.INACTIVE);
        var pendingOrg = organization();
        var pendingMerch = product(pendingOrg, 5);
        withStatus(pendingOrg, OrganizationStatus.PENDING);

        add(auth, draft.getId(), 404);
        add(auth, onSale.getId(), 404);
        add(auth, pendingMerch.getId(), 404);
        add(auth, UUID.randomUUID(), 404);
        add(auth, product(activeOrg, 5).getId(), 201); // control: public merch still works
    }

    @Test void aLineThatStopsBeingPublicIsFlaggedUnavailableAndLeftOutOfTheTotal() throws Exception {
        String auth = "Bearer " + token(user(UserRole.CUSTOMER));
        var staying = organization();
        var leaving = organization();
        var kept = product(staying, 5);
        var lost = product(leaving, 5);
        add(auth, kept.getId(), 201);
        add(auth, lost.getId(), 201);
        withStatus(leaving, OrganizationStatus.INACTIVE);

        mvc.perform(get("/api/v1/customer/cart").header("Authorization", auth)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[?(@.merch.id=='" + kept.getId() + "')].available").value(true))
            .andExpect(jsonPath("$.data.items[?(@.merch.id=='" + lost.getId() + "')].available").value(false))
            .andExpect(jsonPath("$.data.totalAmount", comparesEqualTo(100000.0)));

        var items = json.readTree(mvc.perform(get("/api/v1/customer/cart").header("Authorization", auth)).andReturn().getResponse()
            .getContentAsString()).path("data").path("items");
        String lostItemId = null;
        for (var item : items) if (item.path("merch").path("id").asText().equals(lost.getId().toString())) lostItemId = item.path("id").asText();
        mvc.perform(patch("/api/v1/customer/cart/items/" + lostItemId).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("quantity", 2)))).andExpect(status().isNotFound());
        // It can still be removed.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/customer/cart/items/" + lostItemId)
            .header("Authorization", auth)).andExpect(status().isNoContent());
    }

    @Test void checkoutOfACartWhoseOrganizationWasSuspendedFailsAndLeavesStockAlone() throws Exception {
        String auth = "Bearer " + token(user(UserRole.CUSTOMER));
        var org = organization();
        var product = product(org, 5);
        add(auth, product.getId(), 201);
        withStatus(org, OrganizationStatus.INACTIVE);

        mvc.perform(post("/api/v1/customer/cart/checkout").header("Authorization", auth)).andExpect(status().is4xxClientError());
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(5);
    }
}
