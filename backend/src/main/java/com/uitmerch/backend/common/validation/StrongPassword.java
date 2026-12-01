package com.uitmerch.backend.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Account password policy: 8 to 128 characters with at least one uppercase letter, one lowercase letter and
 * one digit. Null and blank values are left to {@code @NotBlank} so a field reports one error, not two.
 * Because this is bean validation, a violation is reported per field before any service code (and any
 * "does this email already exist" lookup) runs.
 */
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = StrongPasswordValidator.class)
public @interface StrongPassword {
    String message() default "Password must be 8-128 characters and include uppercase, lowercase, and a number";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
