package com.bookshop.support.shop.dto;

import java.time.LocalDate;

/**
 * Shipment tracking for one order, as {@code trackShipment} shows it to the support assistant. The
 * carrier fields are {@code null} while the order has not shipped yet.
 */
public record TrackingDto(String orderId, String status, String carrier, String trackingNo, String lastEvent,
        LocalDate lastScanOn, Integer lastScanDaysAgo, LocalDate estimatedDelivery) {
}
