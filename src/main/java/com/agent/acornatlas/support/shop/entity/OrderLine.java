package com.agent.acornatlas.support.shop.entity;

import java.math.BigDecimal;

/**
 * One book on an order (SPEC 6.7 {@code order_line}), with its title.
 */
public record OrderLine(String bookId, String title, BigDecimal price, int qty) {
}
