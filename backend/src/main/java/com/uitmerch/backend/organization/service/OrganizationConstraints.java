package com.uitmerch.backend.organization.service;

import org.hibernate.exception.ConstraintViolationException;

/**
 * Recognizes the two unique indexes of V59 in a persistence exception, so a service turns exactly those into a 409
 * and lets every other integrity violation (a foreign key, a NOT NULL, a different unique index) surface as the error
 * it is. Matching is by constraint name, never by "some DataIntegrityViolationException".
 */
final class OrganizationConstraints {
    static final String LIVE_NAME = "uq_organizations_name_normalized_live";
    static final String SLUG = "uq_organizations_slug";

    private OrganizationConstraints() {}

    static boolean violates(Throwable failure, String constraint) {
        for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConstraintViolationException cve && constraint.equalsIgnoreCase(cve.getConstraintName())) return true;
            String message = t.getMessage();
            if (message != null && message.contains("\"" + constraint + "\"")) return true; // PostgreSQL: violates unique constraint "name"
        }
        return false;
    }
}
