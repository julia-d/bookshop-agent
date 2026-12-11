package com.agent.acornatlas.support.staff;

import static com.agent.acornatlas.support.testing.HazelScript.proposesRefund;
import static com.agent.acornatlas.support.testing.HazelScript.says;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.input.DecisionInput;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.agent.acornatlas.support.approval.ApprovalRepository;
import com.agent.acornatlas.support.escalation.EscalationRepository;
import com.agent.acornatlas.support.testing.OfflineSpringBootTest;
import com.agent.acornatlas.support.testing.TriageScript;

@OfflineSpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class StaffControllerTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ScriptedChatModel chatModel;

    @Autowired
    ApprovalRepository approvals;

    @Autowired
    EscalationRepository escalations;

    @Autowired
    DecisionModel decisionModel;

    /** The decision model is shared by the tests: no triage script leaks into the next one. */
    @AfterEach
    void resetDecisionModel() {
        reset(decisionModel);
    }

    @Test
    void samSeesThePendingRefundAndApprovesItOnce() {
        chatModel.reply(proposesRefund("I've passed it to Sam.", "AA-1043", "Tiny Engineers", "DAMAGED"));
        assertThat(mvc.post()
            .uri("/api/chat/staff-maya")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"My Tiny Engineers arrived torn.\"}"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.awaitingApproval", value -> assertThat(value).isEqualTo(true));
        long id = approvals.findPendingForSession("staff-maya").orElseThrow().id();

        assertThat(mvc.get().uri("/api/staff/approvals?status=PENDING")).hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[0].id", value -> assertThat(value).isEqualTo((int) id))
            .hasPathSatisfying("$[0].customerName", value -> assertThat(value).isEqualTo("Maya Chen"))
            .hasPathSatisfying("$[0].daysSinceDelivery", value -> assertThat(value).isEqualTo(2))
            .hasPathSatisfying("$[0].amount", value -> assertThat(value).isEqualTo(15.99))
            .hasPathSatisfying("$[0].summary", value -> assertThat(value).asString().startsWith("refund of one copy"));
        assertThat(mvc.get().uri("/api/chat/staff-maya")).bodyJson()
            .hasPathSatisfying("$.awaitingApproval", value -> assertThat(value).isEqualTo(true));
        assertThat(mvc.post()
            .uri("/api/chat/staff-maya")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Any news?\"}")).hasStatus(409)
            .bodyJson()
            .hasPathSatisfying("$.code", code -> assertThat(code).isEqualTo("awaiting-approval"));

        chatModel.reply("Good news: Sam approved your refund.");
        assertThat(decide(id, true)).hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.status", value -> assertThat(value).isEqualTo("APPROVED"));
        assertThat(decide(id, false)).hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.status", value -> assertThat(value).isEqualTo("APPROVED"));
        assertThat(mvc.get().uri("/api/chat/staff-maya")).bodyJson()
            .hasPathSatisfying("$.awaitingApproval", value -> assertThat(value).isEqualTo(false));
        assertThat(mvc.get().uri("/api/staff/approvals?status=PENDING")).bodyJson()
            .hasPathSatisfying("$", list -> assertThat(list).asList().isEmpty());
    }

    @Test
    void aDecisionNeedsApproveAndAnExistingRequest() {
        assertThat(mvc.post()
            .uri("/api/staff/approvals/1")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"note\":\"hm\"}")).hasStatus(400);
        assertThat(decide(999_999, true)).hasStatus(404)
            .bodyJson()
            .hasPathSatisfying("$.code", code -> assertThat(code).isEqualTo("not-found"))
            .hasPathSatisfying("$.detail", detail -> assertThat(detail).isEqualTo("no approval 999999"));
    }

    @Test
    void samSeesTheEscalationAndRepliesWithAVoucher() {
        when(decisionModel.call(any(DecisionInput.class), anyMap())).thenReturn(TriageScript.angry());
        chatModel.replyWhen("You write escalation summaries", "- Customer: Maya\n- Problem: late\n- Tried: nothing yet")
            .reply(says("Sam has your case."));
        assertThat(mvc.post()
            .uri("/api/chat/staff-angry")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Third time I'm writing!\"}"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.escalated", value -> assertThat(value).isEqualTo(true))
            .hasPathSatisfying("$.triage.reason", value -> assertThat(value).isEqualTo("angry"));
        long id = escalations.findBySession("staff-angry").orElseThrow().id();

        assertThat(mvc.get().uri("/api/staff/escalations")).hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[0].id", value -> assertThat(value).isEqualTo((int) id))
            .hasPathSatisfying("$[0].customerName", value -> assertThat(value).isEqualTo("Maya Chen"))
            .hasPathSatisfying("$[0].priority", value -> assertThat(value).isEqualTo("URGENT"))
            .hasPathSatisfying("$[0].summary", value -> assertThat(value).asString().startsWith("- Customer: Maya"))
            .hasPathSatisfying("$[0].triage.unhappyProbability", value -> assertThat(value).isEqualTo(0.85));

        assertThat(reply(id, "{\"text\":\"So sorry, Maya!\",\"voucherCode\":\"SORRY-10\"}")).hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.messages[0].text", value -> assertThat(value).isEqualTo("Third time I'm writing!"))
            .hasPathSatisfying("$.messages[1].author", value -> assertThat(value).isEqualTo("STAFF"))
            .hasPathSatisfying("$.messages[1].text",
                    value -> assertThat(value).isEqualTo("So sorry, Maya!\nVoucher code: SORRY-10"));
        assertThat(mvc.get().uri("/api/chat/staff-angry")).bodyJson()
            .hasPathSatisfying("$.escalated", value -> assertThat(value).isEqualTo(true))
            .hasPathSatisfying("$.awaitingApproval", value -> assertThat(value).isEqualTo(false))
            .hasPathSatisfying("$.transcript[-1:].author", value -> assertThat(value).asList().containsExactly("STAFF"));
    }

    @Test
    void aReplyNeedsTextAValidVoucherAndAnExistingTicket() {
        assertThat(reply(1, "{\"text\":\" \"}")).hasStatus(400);
        assertThat(reply(1, "{\"text\":\"Sorry\",\"voucherCode\":\"no spaces allowed\"}")).hasStatus(400)
            .bodyJson()
            .hasPathSatisfying("$.errors[0].field", field -> assertThat(field).isEqualTo("voucherCode"));
        assertThat(reply(999_999, "{\"text\":\"Sorry\"}")).hasStatus(404);
    }

    private MockMvcTester.MockMvcRequestBuilder reply(long id, String body) {
        return mvc.post()
            .uri("/api/staff/escalations/" + id + "/reply")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body);
    }

    private MockMvcTester.MockMvcRequestBuilder decide(long id, boolean approve) {
        return mvc.post()
            .uri("/api/staff/approvals/" + id)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"approve\":" + approve + ",\"note\":\"Sorry!\"}");
    }

}
