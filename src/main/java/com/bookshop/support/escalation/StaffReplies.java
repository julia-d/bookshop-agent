package com.bookshop.support.escalation;

import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.bookshop.support.escalation.entity.Escalation;
import com.bookshop.support.transcript.Author;
import com.bookshop.support.transcript.TranscriptRepository;

/**
 * Staff replies to an escalated chat (SPEC 4.3). The reply joins the ticket's thread, where the
 * support assistant's escalation note reads it on its next turn, and the customer's transcript,
 * where the chat shows it as "Sam (shop manager)". Nothing goes into session memory.
 */
@Service
public class StaffReplies {

    private final EscalationRepository escalations;

    private final TranscriptRepository transcript;

    public StaffReplies(EscalationRepository escalations, TranscriptRepository transcript) {
        this.escalations = escalations;
        this.transcript = transcript;
    }

    /**
     * @param voucherCode a goodwill voucher staff add; the support assistant never offers one
     * itself
     * @return the ticket, or empty if there is no such ticket
     */
    @Transactional
    public Optional<Escalation> reply(long escalationId, String text, @Nullable String voucherCode) {
        Optional<Escalation> escalation = escalations.findById(escalationId);
        escalation.ifPresent(ticket -> {
            String message = StringUtils.hasText(voucherCode)
                    ? text.strip() + "\nVoucher code: " + voucherCode.strip() : text.strip();
            escalations.addMessage(ticket.id(), Author.STAFF, message);
            transcript.append(ticket.sessionId(), Author.STAFF, message,
                    Map.of("escalationId", ticket.id(), "from", "Sam (shop manager)"));
        });
        return escalation;
    }

}
