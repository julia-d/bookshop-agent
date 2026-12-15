package com.bookshop.support.session;

import java.time.Instant;
import java.util.List;

/**
 * What the behind-the-scenes panel shows about the support assistant's memory of a chat (SPEC 6.4):
 * the number of events in the session log and when compaction happened.
 */
public record SessionMemoryStats(int eventCount, List<Instant> compactions) {

    static final SessionMemoryStats EMPTY = new SessionMemoryStats(0, List.of());

}
