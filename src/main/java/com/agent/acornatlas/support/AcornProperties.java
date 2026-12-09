package com.agent.acornatlas.support;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

/**
 * The app's own settings ({@code acorn.*}, SPEC 6.10).
 */
@ConfigurationProperties("acorn")
public record AcornProperties(@DefaultValue Session session, @DefaultValue Triage triage,
        @DefaultValue Checkpoints checkpoints) {

    /** Where paused runs are kept, so a pending approval survives a restart (scene R). */
    public record Checkpoints(@DefaultValue("./data/checkpoints") String directory) {
    }

    /**
     * Session memory (SPEC 6.4): once {@code compactionTurns} turns are reached, keep only the
     * last {@code keepLastTurns} in Hazel's window.
     */
    public record Session(@DefaultValue("8") int compactionTurns, @DefaultValue("4") int keepLastTurns) {

        public Session {
            Assert.isTrue(keepLastTurns > 0 && keepLastTurns < compactionTurns,
                    "acorn.session: 0 < keep-last-turns < compaction-turns");
        }

    }

    /** Escalation thresholds (SPEC 4.3), used from Phase 4. */
    public record Triage(@DefaultValue("0.6") double angerThreshold, @DefaultValue("0.7") double repeatThreshold) {
    }

}
