package com.bookshop.support.shop.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * One of the current customer's orders, as {@code findOrders} shows it to the support assistant.
 */
public record OrderSummaryDto(String id, LocalDate orderedOn, String status, List<String> titles) {
}
