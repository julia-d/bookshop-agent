package com.agent.acornatlas.support.shop.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import com.agent.acornatlas.support.shop.CustomerRepository;

/**
 * Checks {@link KnownCustomer} against the database. Spring creates it, so the repository is
 * injected.
 */
class KnownCustomerValidator implements ConstraintValidator<KnownCustomer, String> {

    private final CustomerRepository customers;

    KnownCustomerValidator(CustomerRepository customers) {
        this.customers = customers;
    }

    @Override
    public boolean isValid(String customerId, ConstraintValidatorContext context) {
        return customerId == null || customers.exists(customerId);
    }

}
