package com.uitmerch.backend.features;

import com.uitmerch.backend.auth.dto.LoginRequest;
import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.exception.*;
import com.uitmerch.backend.common.security.UserCacheService;
import com.uitmerch.backend.organization.entity.Organization;
import com.uitmerch.backend.common.enums.*;
import com.uitmerch.backend.common.dto.*;
import com.uitmerch.backend.common.security.SecurityCredentials;
import com.uitmerch.backend.common.service.RateLimiterService;
import com.uitmerch.backend.order.dto.*;
import com.uitmerch.backend.order.repository.OrderRepository;
import com.uitmerch.backend.order.service.OrderService;
import com.uitmerch.backend.order.security.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.mockito.ArgumentCaptor;
import java.time.*;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class CheckoutSecurityFeatureTest extends BackendFeatureTest {
    @Autowired CheckoutSecurityService security;
    @Autowired OrderService orders;
    @Autowired OrderRepository repository;
    @Autowired CheckoutActorRepository actors;
    @Autowired GuestTrackingService tracking;
    @Autowired GuestTrackingRepository trackingCredentials;
    @Autowired RateLimiterService rates;
    @Autowired UserCacheService userCache;
    @Autowired JdbcTemplate jdbc;

    private InstantOrderRequest instant(UUID merch,int quantity,UUID id) {
        return new InstantOrderRequest(id, merch, quantity, null);
    }
    private GuestOrderRequest guest(UUID merch,String email,String token) {
        return new GuestOrderRequest(UUID.randomUUID(), token, List.of(new GuestOrderItemRequest(merch, 1)), "Guest", "0901234567", null, email, null);
    }
    private String[] verification(String email) {
        reset(transport);
        UUID challenge=security.challenge(email);drain();
        var capture=ArgumentCaptor.forClass(String.class);verify(transport).sendOtp(eq(email),capture.capture());
        return new String[]{challenge.toString(),capture.getValue()};
    }
    @Test void guestVerificationAttemptsCommitAndExpiredOrForeignCredentialsCannotHoldStock() {
        String email=UUID.randomUUID()+"@uit.edu.vn";var verification=verification(email);
        String wrong=verification[1].equals("000000")?"111111":"000000";
        for(int i=0;i<5;i++)assertThat(security.verify(email,UUID.fromString(verification[0]),wrong)).isNull();
        assertThat(actors.findById("guest:"+SecurityCredentials.hash(email)).orElseThrow().getFailedAttempts()).isEqualTo(5);
        assertThat(security.verify(email,UUID.fromString(verification[0]),verification[1])).isNull();
        verification=verification(email);
        String grant=security.verify(email,UUID.fromString(verification[0]),verification[1]);assertThat(grant).hasSize(43);
        var product=product(organization(),20);
        assertThatThrownBy(()->orders.createGuestOrder(guest(product.getId(),"foreign@uit.edu.vn",grant)))
            .isInstanceOf(AuthenticationException.class);
        var placed=orders.createGuestOrder(guest(product.getId(),email,grant)).getFirst();
        assertThat(placed.userId()).isNull();assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(19);
        tx.executeWithoutResult(s->actors.locked("guest:"+SecurityCredentials.hash(email)).orElseThrow().setVerifiedUntil(Instant.now().minusSeconds(1)));
        assertThatThrownBy(()->orders.createGuestOrder(guest(product.getId(),email,grant))).isInstanceOf(AuthenticationException.class);
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(19);
    }
    @Test void concurrentIdempotencyReplaysOneCheckoutAndConflictingPayloadIsRejected() throws Exception {
        var user=user(UserRole.CUSTOMER);var product=product(organization(),20);UUID key=UUID.randomUUID();
        assertThat(parallel(5,()->orders.createInstantOrder(user.getId(),instant(product.getId(),2,key)))).containsOnly(true);
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(18);
        var original=orders.createInstantOrder(user.getId(),instant(product.getId(),2,key));
        assertThat(repository.findByUserId(user.getId(),PageRequest.of(0,20)).getTotalElements()).isEqualTo(1);
        assertThat(orders.createInstantOrder(user.getId(),instant(product.getId(),2,key)).id()).isEqualTo(original.id());
        assertThatThrownBy(()->orders.createInstantOrder(user.getId(),instant(product.getId(),3,key))).isInstanceOf(AppException.class);
    }
    @Test void quantityAggregationAndConcurrentPendingQuotaCannotBeBypassed() throws Exception {
        var user=user(UserRole.CUSTOMER);var product=product(organization(),100);
        var item6=new GuestOrderItemRequest(product.getId(),6);
        var duplicate=new GuestOrderItemRequest(product.getId(),6);
        var request=new GuestOrderRequest(UUID.randomUUID(), null, List.of(item6, duplicate), "Guest", "0901234567", null, user.getEmail(), null);
        assertThatThrownBy(()->orders.createPublicOrder(user.getId(),request)).isInstanceOf(ValidationException.class);
        assertThat(parallel(8,()->orders.createInstantOrder(user.getId(),instant(product.getId(),1,UUID.randomUUID()))))
            .filteredOn(Boolean::booleanValue).hasSize(3);
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(97);
    }
    @Test void expiryRestoresOnceAndPreventsLateConfirmation() throws Exception {
        var user=user(UserRole.CUSTOMER);var org=organization();var product=product(org,10);
        var result=orders.createInstantOrder(user.getId(),instant(product.getId(),2,UUID.randomUUID()));
        var pending=repository.findById(result.id()).orElseThrow();
        assertThat(pending.getPendingExpiresAt()).isBetween(Instant.now().plusSeconds(47*3600),Instant.now().plusSeconds(49*3600));
        pending.setPendingExpiresAt(Instant.now().minusSeconds(1));repository.saveAndFlush(pending);
        assertThatThrownBy(()->orders.updateOrderStatus(org.getOwnerId(),org.getId(),result.id(),OrderStatus.CONFIRMED)).isInstanceOf(ValidationException.class);
        assertThat(parallel(4,()->orders.expirePendingOrder(result.id()))).containsOnly(true);
        assertThat(repository.findById(result.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(10);
    }
    @Test void guestTrackingRequiresEmailPossessionAndRedactsPrivateFields() throws Exception {
        String email=UUID.randomUUID()+"@uit.edu.vn";var verification=verification(email);
        var token=security.verify(email,UUID.fromString(verification[0]),verification[1]);
        var result=orders.createGuestOrder(guest(product(organization(),10).getId(),email,token)).getFirst();
        reset(transport);tracking.request(result.id(),email);drain();
        var message=ArgumentCaptor.forClass(String.class);
        verify(transport).sendAnnouncement(eq(email),eq("Mã tra cứu đơn hàng"),message.capture());
        var matcher=Pattern.compile("[A-Za-z0-9_-]{43}").matcher(message.getValue());assertThat(matcher.find()).isTrue();
        String credential=matcher.group();
        assertThatThrownBy(()->tracking.read(result.id(),null)).isInstanceOf(ResourceNotFoundException.class);
        var read=tracking.read(result.id(),credential);assertThat(read.guestEmail()).isNull();assertThat(read.guestPhone()).isNull();assertThat(read.note()).isNull();
        mvc.perform(get("/api/v1/public/orders/"+result.id()).param("email",email)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/orders/"+result.id()+"/tracking").header("X-Guest-Tracking",credential))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        var row=trackingCredentials.findById(result.id()).orElseThrow();row.setExpiresAt(Instant.now().minusSeconds(1));trackingCredentials.save(row);
        assertThatThrownBy(()->tracking.read(result.id(),credential)).isInstanceOf(ResourceNotFoundException.class);
    }
    @Test void sharedRateLimitSerializesConcurrentRequestsAndSurvivesFacadeReplacement() throws Exception {
        String key="security-test:"+UUID.randomUUID();
        assertThat(parallel(8,()->{if(!rates.isAllowed(key,3,Duration.ofMinutes(5)))throw new ValidationException("Limited");}))
            .filteredOn(Boolean::booleanValue).hasSize(3);
        assertThat(rates.isAllowed(key,3,Duration.ofMinutes(5))).isFalse();
    }
    @Test void authenticatedAndGuestCheckoutsShareTheSameBuyerQuota() {
        var customer=user(UserRole.CUSTOMER);var product=product(organization(),10);
        var verification=verification(customer.getEmail());
        String grant=security.verify(customer.getEmail(),UUID.fromString(verification[0]),verification[1]);
        orders.createGuestOrder(guest(product.getId(),customer.getEmail(),grant));
        orders.createInstantOrder(customer.getId(),instant(product.getId(),1,UUID.randomUUID()));
        orders.createInstantOrder(customer.getId(),instant(product.getId(),1,UUID.randomUUID()));
        assertThatThrownBy(()->orders.createGuestOrder(guest(product.getId(),customer.getEmail(),grant))).isInstanceOf(ValidationException.class);
        assertThatThrownBy(()->orders.createInstantOrder(customer.getId(),instant(product.getId(),1,UUID.randomUUID()))).isInstanceOf(ValidationException.class);
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(7);
    }
    @Test void notificationStreamsRejectTokensInQueryStrings() throws Exception {
        var customer=user(UserRole.CUSTOMER);
        mvc.perform(get("/api/v1/customer/notifications/stream").param("token",token(customer)))
            .andExpect(status().isUnauthorized());
    }
    @Test void organizationsThatAreNotActiveCannotAcceptStockReservations() {
        var customer=user(UserRole.CUSTOMER);var org=organization();var product=product(org,10);
        withStatus(org,OrganizationStatus.INACTIVE);
        assertThatThrownBy(()->orders.createInstantOrder(customer.getId(),instant(product.getId(),1,UUID.randomUUID()))).isInstanceOf(ValidationException.class);
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(10);
    }

    // ---- whether a shop can sell is decided by its organization, never by its owner's login account ----------
    // V46 disables seed accounts that still carry the public seed password. The owner check that used to sit in
    // CheckoutSecurityService.availableProducts turned that account lock into "the shop cannot sell".

    private static final String SEED_PASSWORD = "UIT@2025";
    private static final String SEED_HASH = "$2a$10$bJMeGHBL0q8J4kceezsn7uR48Kcm45xd2UpNwzJzJkJCh2e7hJPqe";
    private static final String ORGANIZER_PROBE = "/api/v1/organizer/notifications/unread-count";

    private void setOwnerAccount(Organization org, boolean active, boolean verified) {
        User owner = users.findById(org.getOwnerId()).orElseThrow();
        owner.setActive(active);
        owner.setVerified(verified);
        users.saveAndFlush(owner);
    }
    private void runMigration(String file) throws IOException {
        jdbc.execute(new ClassPathResource("db/migration/" + file).getContentAsString(StandardCharsets.UTF_8));
    }

    @ParameterizedTest(name = "owner active={0}, verified={1}")
    @CsvSource({"false,true", "false,false", "true,false", "true,true"})
    void anActiveOrganizationAcceptsOrdersWhateverTheStateOfItsOwnersAccount(boolean ownerActive, boolean ownerVerified) {
        var customer=user(UserRole.CUSTOMER);var org=organization();var product=product(org,10);
        setOwnerAccount(org,ownerActive,ownerVerified);
        orders.createInstantOrder(customer.getId(),instant(product.getId(),1,UUID.randomUUID()));
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(9);
    }

    @Test void aCartLineOfAnOrganizationWhoseOwnerAccountIsDisabledCanBeCheckedOut() throws Exception {
        var customer=user(UserRole.CUSTOMER);var org=organization();var product=product(org,10);
        String bearer="Bearer "+token(customer);
        mvc.perform(post("/api/v1/customer/cart/items").header("Authorization",bearer).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("merchId",product.getId(),"quantity",1)))).andExpect(status().isCreated());
        setOwnerAccount(org,false,true);
        mvc.perform(post("/api/v1/customer/cart/checkout").header("Authorization",bearer).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("requestId",UUID.randomUUID())))).andExpect(status().isCreated());
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(9);
    }

    @Test void aGuestCanOrderFromAnOrganizationWhoseOwnerAccountIsDisabled() {
        String email=UUID.randomUUID()+"@uit.edu.vn";var verification=verification(email);
        String grant=security.verify(email,UUID.fromString(verification[0]),verification[1]);
        var org=organization();var product=product(org,10);
        setOwnerAccount(org,false,true);
        orders.createGuestOrder(guest(product.getId(),email,grant));
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(9);
    }

    @ParameterizedTest
    @EnumSource(OrganizationStatus.class)
    void checkoutAcceptsExactlyWhatThePublicCatalogShows(OrganizationStatus status) {
        var customer=user(UserRole.CUSTOMER);var org=organization();var product=product(org,10);
        setOwnerAccount(org,false,true); // must not matter in either direction
        withStatus(org,status);
        boolean shownPublicly=!merch.findPublicByIds(List.of(product.getId())).isEmpty();
        assertThat(shownPublicly).isEqualTo(status==OrganizationStatus.ACTIVE);
        if (shownPublicly) {
            orders.createInstantOrder(customer.getId(),instant(product.getId(),1,UUID.randomUUID()));
            assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(9);
        } else {
            assertThatThrownBy(()->orders.createInstantOrder(customer.getId(),instant(product.getId(),1,UUID.randomUUID())))
                .isInstanceOf(ValidationException.class);
            assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(10);
        }
    }

    @Test void aSeedAccountDisabledByV46CannotSignInWhileItsOrganizationSells() throws Exception {
        User owner=users.save(User.builder().email(UUID.randomUUID()+"@uit.edu.vn").fullName("Seed Organizer")
            .passwordHash(SEED_HASH).role(UserRole.ORGANIZER).isVerified(true).build());
        var org=organizations.save(Organization.builder().ownerId(owner.getId()).name("Seed "+UUID.randomUUID())
            .status(OrganizationStatus.ACTIVE).build());
        var product=product(org,10);var customer=user(UserRole.CUSTOMER);
        // Before V46 the public seed password signs in: the hash is the seed one, so the refusals below are not vacuous.
        var session=auth.login(new LoginRequest(owner.getEmail(),SEED_PASSWORD));
        mvc.perform(get(ORGANIZER_PROBE).header("Authorization","Bearer "+session.token())).andExpect(status().isOk());

        runMigration("V46__disable_unchanged_seed_credentials.sql");
        userCache.evict(owner.getId()); // V46 runs before the first request in production, so no cached copy exists there

        assertThat(users.findById(owner.getId()).orElseThrow().isActive()).isFalse();
        assertThatThrownBy(()->auth.login(new LoginRequest(owner.getEmail(),SEED_PASSWORD))).isInstanceOf(AuthenticationException.class);
        assertThatThrownBy(()->auth.refreshToken(session.refreshToken())).isInstanceOf(AuthenticationException.class);
        mvc.perform(get(ORGANIZER_PROBE).header("Authorization","Bearer "+session.token())).andExpect(status().isUnauthorized());

        orders.createInstantOrder(customer.getId(),instant(product.getId(),1,UUID.randomUUID()));
        assertThat(merch.findById(product.getId()).orElseThrow().getStock()).isEqualTo(9);
        // Selling did not reopen the account.
        assertThat(users.findById(owner.getId()).orElseThrow().isActive()).isFalse();
        assertThatThrownBy(()->auth.login(new LoginRequest(owner.getEmail(),SEED_PASSWORD))).isInstanceOf(AuthenticationException.class);
    }
}
