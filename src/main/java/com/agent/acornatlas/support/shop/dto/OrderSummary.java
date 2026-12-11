package com.agent.acornatlas.support.shop.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * One of the current customer's orders, as {@code findOrders} shows it to Hazel.
 */
public record OrderSummary(String id, LocalDate orderedOn, String status, List<String> titles) {
}
