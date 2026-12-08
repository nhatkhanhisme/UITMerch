package com.uitmerch.backend.organization.dto;

import com.uitmerch.backend.common.enums.OrganizationType;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The organization type a user may send: everything except OFFICIAL_STORE. A violation is a field error on {@code type}. */
@Documented
@Constraint(validatedBy = UserAssignableType.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface UserAssignableType {
    String message() default "OFFICIAL_STORE can only be assigned by an administrator";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<UserAssignableType, OrganizationType> {
        @Override public boolean isValid(OrganizationType value, ConstraintValidatorContext context) {
            return value == null || value.userAssignable();
        }
    }
}
