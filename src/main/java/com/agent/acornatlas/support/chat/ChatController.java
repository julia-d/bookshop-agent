package com.agent.acornatlas.support.chat;

import java.util.List;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.agent.acornatlas.support.agent.ChatTurn;
import com.agent.acornatlas.support.agent.SupportDesk;
import com.agent.acornatlas.support.agent.ToolCallRecord;
import com.agent.acornatlas.support.escalation.TriageResult;
import com.agent.acornatlas.support.session.SessionMemoryInspector;
import com.agent.acornatlas.support.session.SessionMemoryStats;
import com.agent.acornatlas.support.shop.CustomerRepository;
import com.agent.acornatlas.support.transcript.TranscriptEntry;
import com.agent.acornatlas.support.transcript.TranscriptRepository;

/**
 * The customer chat API: post a message and get Hazel's reply and her tool calls; read the
 * chat back with its memory stats.
 */
@RestController
@RequestMapping("/api/chat")
class ChatController {

    /** Fits chat_session.session_id (VARCHAR(64)). */
    private static final Pattern SESSION_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final SupportDesk supportDesk;

    private final CustomerRepository customers;

    private final TranscriptRepository transcript;

    private final SessionMemoryInspector memory;

    ChatController(SupportDesk supportDesk, CustomerRepository customers, TranscriptRepository transcript,
            SessionMemoryInspector memory) {
        this.supportDesk = supportDesk;
        this.customers = customers;
        this.transcript = transcript;
        this.memory = memory;
    }

    /**
     * The chat as the UI shows it, plus what the behind-the-scenes panel needs (SPEC 6.8). An
     * unknown session is an empty chat.
     */
    @GetMapping("/{sessionId}")
    ChatState get(@PathVariable String sessionId) {
        checkSessionId(sessionId);
        return new ChatState(transcript.list(sessionId), supportDesk.isAwaitingApproval(sessionId),
                supportDesk.isEscalated(sessionId), memory.stats(sessionId));
    }

    @PostMapping("/{sessionId}")
    ChatResponse post(@PathVariable String sessionId, @RequestBody ChatRequest request) {
        checkSessionId(sessionId);
        if (request.text() == null || request.text().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "text is required");
        }
        if (request.customerId() == null || !customers.exists(request.customerId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown customer");
        }
        ChatTurn turn = supportDesk.handle(sessionId, request.customerId(), request.text());
        return new ChatResponse(turn.awaitingApproval(), turn.escalated(),
                List.of(new ChatMessage("HAZEL", turn.reply())), turn.triage(), turn.toolCalls());
    }

    private static void checkSessionId(String sessionId) {
        if (!SESSION_ID.matcher(sessionId).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid session id");
        }
    }

    record ChatRequest(String customerId, String text) {
    }

    record ChatState(List<TranscriptEntry> transcript, boolean awaitingApproval, boolean escalated,
            SessionMemoryStats memory) {
    }

    record ChatMessage(String author, String text) {
    }

    record ChatResponse(boolean awaitingApproval, boolean escalated, List<ChatMessage> messages,
            @Nullable TriageResult triage, List<ToolCallRecord> toolCalls) {
    }

}
