package com.bookshop.support.agent.graph;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Where paused runs are kept ({@code bookshop.checkpoints.*}), so a pending approval survives a
 * restart (scene R).
 */
@ConfigurationProperties("bookshop.checkpoints")
public record CheckpointProperties(@DefaultValue("./data/checkpoints") String directory) {
}
