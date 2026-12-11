package com.agent.acornatlas.support.shop.dto;

import java.time.LocalDate;

/**
 * Shipment tracking for one order, as {@code trackShipment} shows it to Hazel. The carrier
 * fields are {@code null} while the order has not shipped yet.
 */
public record Tracking(String orderId, String status, String carrier, String trackingNo, String lastEvent,
        LocalDate lastScanOn, Integer lastScanDaysAgo, LocalDate estimatedDelivery) {
}
