package com.bookshop.support.chat;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.bookshop.support.agent.desk.ChatTurn;
import com.bookshop.support.agent.desk.SupportDesk;
import com.bookshop.support.chat.dto.ChatMessageDto;
import com.bookshop.support.chat.dto.ChatRequestDto;
import com.bookshop.support.chat.dto.ChatResponseDto;
import com.bookshop.support.chat.dto.ChatStateDto;
import com.bookshop.support.session.SessionMemoryInspector;
import com.bookshop.support.transcript.TranscriptRepository;

/**
 * The customer chat API: post a message and get the support assistant's reply and its tool calls;
 * read the chat back with its memory stats. Invalid input is a 400 from Spring's method validation.
 */
@RestController
@RequestMapping("/api/chat")
class SupportChatController {

    /** Fits chat_session.session_id (VARCHAR(64)). */
    private static final String SESSION_ID = "[A-Za-z0-9_-]{1,64}";

    private final SupportDesk supportDesk;

    private final TranscriptRepository transcript;

    private final SessionMemoryInspector memory;

    SupportChatController(SupportDesk supportDesk, TranscriptRepository transcript, SessionMemoryInspector memory) {
        this.supportDesk = supportDesk;
        this.transcript = transcript;
        this.memory = memory;
    }

    /**
     * The chat as the UI shows it, plus what the behind-the-scenes panel needs (SPEC 6.8). An
     * unknown session is an empty chat.
     */
    @GetMapping("/{sessionId}")
    ChatStateDto get(@PathVariable @Pattern(regexp = SESSION_ID) String sessionId) {
        return new ChatStateDto(transcript.list(sessionId), supportDesk.isAwaitingApproval(sessionId),
                supportDesk.isEscalated(sessionId), memory.stats(sessionId));
    }

    @PostMapping("/{sessionId}")
    ChatResponseDto post(@PathVariable @Pattern(regexp = SESSION_ID) String sessionId,
            @RequestBody @Valid ChatRequestDto request) {
        ChatTurn turn = supportDesk.handle(sessionId, request.customerId(), request.text());
        return new ChatResponseDto(turn.awaitingApproval(), turn.escalated(),
                List.of(new ChatMessageDto("SUPPORT_ASSISTANT", turn.reply())), turn.triage(), turn.toolCalls());
    }

}
