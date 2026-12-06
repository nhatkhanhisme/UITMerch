package com.uitmerch.backend.features;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.exception.ForbiddenException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.organization.access.OrgAccess;
import com.uitmerch.backend.organization.access.OrganizationPermission;
import com.uitmerch.backend.organization.entity.OrganizationMember;
import com.uitmerch.backend.organization.entity.OrganizationMemberRole;
import com.uitmerch.backend.organization.repository.OrganizationRepository;
import java.util.EnumSet;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** The membership gate: 404 for anyone who is not a member, 403 for a member without the permission. */
@EnabledIfEnvironmentVariable(named="UITMERCH_TEST_DATABASE_URL",matches="jdbc:postgresql:.*")
class OrgAccessFeatureTest extends BackendFeatureTest {
    @Autowired OrgAccess access;
    @MockitoSpyBean OrganizationRepository organizationRepository;

    @AfterEach void endRequest() { RequestContextHolder.resetRequestAttributes(); }

    private com.uitmerch.backend.auth.entity.User manager(com.uitmerch.backend.organization.entity.Organization org) {
        var user = user(UserRole.ORGANIZER);
        organizationMembers.save(new OrganizationMember(org.getId(), user.getId(), OrganizationMemberRole.MANAGER));
        return user;
    }

    @Test void theOwnerHasEveryPermissionAndGetsTheOrganizationBack() {
        var org = organization();
        for (OrganizationPermission permission : OrganizationPermission.values())
            assertThat(access.require(org.getOwnerId(), org.getId(), permission).getId()).isEqualTo(org.getId());
        assertThat(access.requireMember(org.getOwnerId(), org.getId()).getId()).isEqualTo(org.getId());
    }

    @Test void aManagerCanWriteCatalogAndManageOrdersButNothingElse() {
        var org = organization();
        var manager = manager(org);
        assertThat(OrganizationMemberRole.MANAGER.permissions())
            .containsExactlyInAnyOrder(OrganizationPermission.CATALOG_WRITE, OrganizationPermission.ORDER_MANAGE);
        assertThat(OrganizationMemberRole.OWNER.permissions()).containsExactlyInAnyOrderElementsOf(EnumSet.allOf(OrganizationPermission.class));
        access.require(manager.getId(), org.getId(), OrganizationPermission.CATALOG_WRITE);
        access.require(manager.getId(), org.getId(), OrganizationPermission.ORDER_MANAGE);
        access.requireMember(manager.getId(), org.getId());
        for (OrganizationPermission missing : new OrganizationPermission[]{OrganizationPermission.ORG_SETTINGS, OrganizationPermission.MEMBER_MANAGE})
            assertThatThrownBy(() -> access.require(manager.getId(), org.getId(), missing)).isInstanceOf(ForbiddenException.class);
    }

    @Test void everyoneWhoIsNotAMemberGetsTheSame404() {
        var org = organization();
        var otherOwner = organization().getOwnerId();
        var admin = user(UserRole.ADMIN).getId();
        var stranger = user(UserRole.ORGANIZER).getId();
        var customer = user(UserRole.CUSTOMER).getId();
        for (UUID who : new UUID[]{otherOwner, admin, stranger, customer})
            for (OrganizationPermission permission : OrganizationPermission.values())
                assertThatThrownBy(() -> access.require(who, org.getId(), permission))
                    .isInstanceOf(ResourceNotFoundException.class).hasMessage("Organization not found for this account.");
        assertThatThrownBy(() -> access.requireMember(admin, org.getId())).isInstanceOf(ResourceNotFoundException.class);
        // An organization that does not exist looks exactly the same.
        assertThatThrownBy(() -> access.require(org.getOwnerId(), UUID.randomUUID(), OrganizationPermission.ORDER_MANAGE))
            .isInstanceOf(ResourceNotFoundException.class).hasMessage("Organization not found for this account.");
    }

    @Test void withinOneRequestTheMembershipIsLoadedOnce() {
        var org = organization();
        var other = organization();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        clearInvocations(organizationRepository);

        access.require(org.getOwnerId(), org.getId(), OrganizationPermission.ORDER_MANAGE);
        access.require(org.getOwnerId(), org.getId(), OrganizationPermission.CATALOG_WRITE);
        access.requireMember(org.getOwnerId(), org.getId());
        verify(organizationRepository, times(1)).findMembership(any(), any());

        // The cache is keyed by user and organization: another pair is a new lookup, and a denial is never cached as a grant.
        assertThatThrownBy(() -> access.require(org.getOwnerId(), other.getId(), OrganizationPermission.ORDER_MANAGE)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> access.require(org.getOwnerId(), other.getId(), OrganizationPermission.ORDER_MANAGE)).isInstanceOf(ResourceNotFoundException.class);
        verify(organizationRepository, times(3)).findMembership(any(), any());
    }

    @Test void aNewRequestSeesAMembershipThatWasRemoved() {
        var org = organization();
        var manager = manager(org);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        access.require(manager.getId(), org.getId(), OrganizationPermission.ORDER_MANAGE);
        jdbc.update("DELETE FROM organization_members WHERE org_id = ? AND user_id = ?", org.getId(), manager.getId());

        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        assertThatThrownBy(() -> access.require(manager.getId(), org.getId(), OrganizationPermission.ORDER_MANAGE)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test void withoutARequestNothingIsCached() {
        var org = organization();
        RequestContextHolder.resetRequestAttributes(); // the Spring test framework binds a mock request by default
        clearInvocations(organizationRepository);
        access.require(org.getOwnerId(), org.getId(), OrganizationPermission.ORDER_MANAGE);
        access.require(org.getOwnerId(), org.getId(), OrganizationPermission.ORDER_MANAGE);
        verify(organizationRepository, times(2)).findMembership(any(), any());
    }
}
