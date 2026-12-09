package com.agent.acornatlas.support.shop;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * One order with its lines, for validating and carrying out a proposed action.
 */
public record OrderDetail(String id, String customerId, String status, String address,
        @Nullable LocalDate deliveredOn, List<Line> lines) {

    public record Line(String bookId, String title, BigDecimal price, int qty) {
    }

}
