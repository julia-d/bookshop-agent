package com.bookshop.support.escalation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Escalation thresholds (SPEC 4.3, {@code bookshop.triage.*}).
 */
@ConfigurationProperties("bookshop.triage")
public record TriageProperties(@DefaultValue("0.6") double angerThreshold, @DefaultValue("0.7") double repeatThreshold) {
}
