package com.agent.acornatlas.support.shop.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * The value is the id of a customer in the {@code customer} table. {@code null} passes: add
 * {@code @NotNull} where the id is required.
 */
@Documented
@Constraint(validatedBy = KnownCustomerValidator.class)
@Target({ ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT })
@Retention(RetentionPolicy.RUNTIME)
public @interface KnownCustomer {

    String message() default "unknown customer";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

}
