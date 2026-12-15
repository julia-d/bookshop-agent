package com.bookshop.support.session;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

/**
 * Session memory (SPEC 6.4, {@code bookshop.session.*}): once {@code compactionTurns} turns are
 * reached, keep only the last {@code keepLastTurns} in the support assistant's window.
 */
@ConfigurationProperties("bookshop.session")
public record SessionMemoryProperties(@DefaultValue("8") int compactionTurns, @DefaultValue("4") int keepLastTurns) {

    public SessionMemoryProperties {
        Assert.isTrue(keepLastTurns > 0 && keepLastTurns < compactionTurns,
                "bookshop.session: 0 < keep-last-turns < compaction-turns");
    }

}
