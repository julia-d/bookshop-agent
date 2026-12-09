package com.agent.acornatlas.support.chat;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.agent.acornatlas.support.agent.ChatTurn;
import com.agent.acornatlas.support.agent.SupportDesk;
import com.agent.acornatlas.support.agent.ToolCallRecord;
import com.agent.acornatlas.support.shop.CustomerRepository;

/**
 * The customer chat API. Phase 1: post a message, get Hazel's reply and her tool calls.
 */
@RestController
@RequestMapping("/api/chat")
class ChatController {

    /** Fits chat_session.session_id (VARCHAR(64)). */
    private static final Pattern SESSION_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final SupportDesk supportDesk;

    private final CustomerRepository customers;

    ChatController(SupportDesk supportDesk, CustomerRepository customers) {
        this.supportDesk = supportDesk;
        this.customers = customers;
    }

    @PostMapping("/{sessionId}")
    ChatResponse post(@PathVariable String sessionId, @RequestBody ChatRequest request) {
        if (!SESSION_ID.matcher(sessionId).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid session id");
        }
        if (request.text() == null || request.text().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "text is required");
        }
        if (request.customerId() == null || !customers.exists(request.customerId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown customer");
        }
        ChatTurn turn = supportDesk.handle(sessionId, request.customerId(), request.text());
        // awaitingApproval, escalated and triage get real values in Phases 3 and 4 (SPEC 6.8).
        return new ChatResponse(false, false, List.of(new ChatMessage("HAZEL", turn.reply())), null,
                turn.toolCalls());
    }

    record ChatRequest(String customerId, String text) {
    }

    record ChatMessage(String author, String text) {
    }

    record ChatResponse(boolean awaitingApproval, boolean escalated, List<ChatMessage> messages, Object triage,
            List<ToolCallRecord> toolCalls) {
    }

}
