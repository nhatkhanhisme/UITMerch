package com.uitmerch.backend.organization.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** Only the named unique index counts as a name conflict; every other integrity violation must stay an error. */
class OrganizationConstraintsTest {
    private static DataIntegrityViolationException wrap(Throwable cause) { return new DataIntegrityViolationException("could not execute statement", cause); }

    @Test void theLiveNameIndexIsRecognizedThroughTheWrappers() {
        var violation = new ConstraintViolationException("duplicate", new SQLException("x"), "uq_organizations_name_normalized_live");
        assertThat(OrganizationConstraints.violates(wrap(violation), OrganizationConstraints.LIVE_NAME)).isTrue();
        assertThat(OrganizationConstraints.violates(wrap(violation), OrganizationConstraints.SLUG)).isFalse();
    }

    @Test void theSlugIndexIsNotTheNameIndex() {
        var violation = new ConstraintViolationException("duplicate", new SQLException("x"), "uq_organizations_slug");
        assertThat(OrganizationConstraints.violates(wrap(violation), OrganizationConstraints.SLUG)).isTrue();
        assertThat(OrganizationConstraints.violates(wrap(violation), OrganizationConstraints.LIVE_NAME)).isFalse();
    }

    @Test void otherViolationsAreNotNameConflicts() {
        var foreignKey = new ConstraintViolationException("fk", new SQLException("x"), "organization_members_user_id_fkey");
        var notNull = new SQLException("null value in column \"slug\" of relation \"organizations\" violates not-null constraint");
        assertThat(OrganizationConstraints.violates(wrap(foreignKey), OrganizationConstraints.LIVE_NAME)).isFalse();
        assertThat(OrganizationConstraints.violates(wrap(notNull), OrganizationConstraints.LIVE_NAME)).isFalse();
        assertThat(OrganizationConstraints.violates(new IllegalStateException("boom"), OrganizationConstraints.LIVE_NAME)).isFalse();
    }

    @Test void thePostgresMessageIsRecognizedWhenNoConstraintNameIsExposed() {
        var plain = new SQLException("ERROR: duplicate key value violates unique constraint \"uq_organizations_name_normalized_live\"");
        assertThat(OrganizationConstraints.violates(wrap(plain), OrganizationConstraints.LIVE_NAME)).isTrue();
    }
}
