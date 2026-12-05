package com.uitmerch.backend.organization.entity;

import static com.uitmerch.backend.common.enums.OrganizationStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.uitmerch.backend.common.enums.OrganizationStatus;
import com.uitmerch.backend.common.exception.ConflictException;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The organization lifecycle as a pure table: no database, so every pair is checked. */
class OrganizationStateMachineTest {
    private static final Map<OrganizationStatus, Set<OrganizationStatus>> ALLOWED = Map.of(
        PENDING, EnumSet.of(ACTIVE, REJECTED),
        REJECTED, EnumSet.of(PENDING, ARCHIVED),
        ACTIVE, EnumSet.of(SUSPENDED),
        SUSPENDED, EnumSet.of(ACTIVE, ARCHIVED),
        ARCHIVED, EnumSet.noneOf(OrganizationStatus.class),
        INACTIVE, EnumSet.noneOf(OrganizationStatus.class));

    private Organization in(OrganizationStatus status) {
        return Organization.builder().ownerId(UUID.randomUUID()).name("x").status(status).build();
    }

    @ParameterizedTest @EnumSource(OrganizationStatus.class)
    void everyPairFollowsTheTableAndAWrongOneIsA409(OrganizationStatus from) {
        for (OrganizationStatus to : OrganizationStatus.values()) {
            Organization org = in(from);
            if (ALLOWED.get(from).contains(to)) {
                var row = org.changeStatus(to, "why", Instant.now(), null, StatusChangeSource.API);
                assertThat(org.getStatus()).isEqualTo(to);
                assertThat(row.getFromStatus()).isEqualTo(from);
                assertThat(row.getToStatus()).isEqualTo(to);
            } else {
                assertThatThrownBy(() -> org.changeStatus(to, "why", Instant.now(), null, StatusChangeSource.API))
                    .isInstanceOf(ConflictException.class);
                assertThat(org.getStatus()).isEqualTo(from);
            }
            assertThat(from.canMoveTo(to)).isEqualTo(ALLOWED.get(from).contains(to));
        }
    }

    @Test void theReasonIsClearedWhenTheOrganizationBecomesActiveOrPendingAgain() {
        Organization org = in(PENDING);
        org.reject("missing documents", null, StatusChangeSource.API, Instant.now());
        assertThat(org.getStatusReason()).isEqualTo("missing documents");
        org.resubmit(null, StatusChangeSource.API, Instant.now());
        assertThat(org.getStatusReason()).isNull();
        org.approve(null, StatusChangeSource.API, Instant.now());
        assertThat(org.getStatusReason()).isNull();
        org.suspend("policy", null, StatusChangeSource.API, Instant.now());
        assertThat(org.getStatusReason()).isEqualTo("policy");
        org.reactivate(null, StatusChangeSource.API, Instant.now());
        assertThat(org.getStatusReason()).isNull();
    }

    @Test void eachActionMapsToItsTransition() {
        Map<String, BiFunction<Organization, Instant, Object>> actions = Map.of(
            "approve", (o, t) -> o.approve(null, StatusChangeSource.API, t),
            "reject", (o, t) -> o.reject("r", null, StatusChangeSource.API, t),
            "suspend", (o, t) -> o.suspend("r", null, StatusChangeSource.API, t),
            "reactivate", (o, t) -> o.reactivate(null, StatusChangeSource.API, t),
            "resubmit", (o, t) -> o.resubmit(null, StatusChangeSource.API, t),
            "archive", (o, t) -> o.archive("r", null, StatusChangeSource.API, t));
        Map<String, OrganizationStatus[]> fromTo = Map.of(
            "approve", new OrganizationStatus[]{PENDING, ACTIVE}, "reject", new OrganizationStatus[]{PENDING, REJECTED},
            "suspend", new OrganizationStatus[]{ACTIVE, SUSPENDED}, "reactivate", new OrganizationStatus[]{SUSPENDED, ACTIVE},
            "resubmit", new OrganizationStatus[]{REJECTED, PENDING}, "archive", new OrganizationStatus[]{SUSPENDED, ARCHIVED});
        fromTo.forEach((name, pair) -> {
            Organization org = in(pair[0]);
            actions.get(name).apply(org, Instant.now());
            assertThat(org.getStatus()).as(name).isEqualTo(pair[1]);
        });
    }

    @Test void approveAndReactivateEachStartFromOneStatusOnly() {
        assertThatThrownBy(() -> in(SUSPENDED).approve(null, StatusChangeSource.API, Instant.now())).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> in(PENDING).reactivate(null, StatusChangeSource.API, Instant.now())).isInstanceOf(ConflictException.class);
    }

    @Test void legacyInactiveIsFrozenWithAMessageThatSaysSo() {
        assertThatThrownBy(() -> in(INACTIVE).approve(null, StatusChangeSource.API, Instant.now()))
            .isInstanceOf(ConflictException.class).hasMessageContaining("legacy");
    }
}
