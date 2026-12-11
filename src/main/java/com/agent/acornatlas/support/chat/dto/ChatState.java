package com.agent.acornatlas.support.chat.dto;

import java.util.List;

import com.agent.acornatlas.support.session.SessionMemoryStats;
import com.agent.acornatlas.support.transcript.entity.TranscriptEntry;

/**
 * The chat as the UI shows it, plus what the behind-the-scenes panel needs (SPEC 6.8).
 */
public record ChatState(List<TranscriptEntry> transcript, boolean awaitingApproval, boolean escalated,
        SessionMemoryStats memory) {
}
