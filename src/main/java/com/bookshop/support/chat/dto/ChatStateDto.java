package com.bookshop.support.chat.dto;

import java.util.List;

import com.bookshop.support.session.SessionMemoryStats;
import com.bookshop.support.transcript.entity.TranscriptEntry;

/**
 * The chat as the UI shows it, plus what the behind-the-scenes panel needs (SPEC 6.8).
 */
public record ChatStateDto(List<TranscriptEntry> transcript, boolean awaitingApproval, boolean escalated,
        SessionMemoryStats memory) {
}
