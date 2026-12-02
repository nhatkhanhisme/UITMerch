package com.uitmerch.backend.features;

import com.uitmerch.backend.common.enums.MerchItemStatus;
import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.enums.UserRole;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A wishlist must not be a way to read merch the public cannot see. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class WishlistVisibilityFeatureTest extends BackendFeatureTest {
    private static final String ROUTE = "/api/v1/customer/wishlist";

    @Test void hiddenMerchCannotBeWishlistedAndItsDetailsAreNeverReturned() throws Exception {
        String auth = "Bearer " + token(user(UserRole.CUSTOMER));
        var org = organization();
        var draft = product(org, 5);
        draft.setStatus(MerchItemStatus.DRAFT);
        merch.saveAndFlush(draft);
        var suspended = organization();
        var onSaleOfSuspended = product(suspended, 5);
        withStatus(suspended, OrganizationStatus.INACTIVE);

        for (UUID hidden : new UUID[]{draft.getId(), onSaleOfSuspended.getId(), UUID.randomUUID()})
            mvc.perform(post(ROUTE + "/" + hidden).header("Authorization", auth)).andExpect(status().isNotFound());
        mvc.perform(get(ROUTE).header("Authorization", auth)).andExpect(status().isOk()).andExpect(jsonPath("$.data.items", hasSize(0)));
    }

    @Test void aWishlistedLineDisappearsWhileHiddenAndComesBackWhenPublicAgain() throws Exception {
        String auth = "Bearer " + token(user(UserRole.CUSTOMER));
        var org = organization();
        var product = product(org, 5);
        mvc.perform(post(ROUTE + "/" + product.getId()).header("Authorization", auth)).andExpect(status().is2xxSuccessful());
        mvc.perform(get(ROUTE).header("Authorization", auth)).andExpect(jsonPath("$.data.items", hasSize(1)));

        withStatus(org, OrganizationStatus.INACTIVE);
        mvc.perform(get(ROUTE).header("Authorization", auth)).andExpect(status().isOk()).andExpect(jsonPath("$.data.items", hasSize(0)));

        withStatus(org, OrganizationStatus.ACTIVE); // the stored line was kept
        mvc.perform(get(ROUTE).header("Authorization", auth)).andExpect(jsonPath("$.data.items", hasSize(1)));
    }
}
