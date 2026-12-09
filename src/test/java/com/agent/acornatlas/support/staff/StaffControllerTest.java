package com.agent.acornatlas.support.staff;

import static com.agent.acornatlas.support.testing.HazelScript.proposesRefund;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.agent.acornatlas.support.approval.ApprovalRepository;
import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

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
            .content("{\"customerId\":\"maya\",\"text\":\"Any news?\"}")).hasStatus(409);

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
        assertThat(decide(999_999, true)).hasStatus(404);
    }

    private MockMvcTester.MockMvcRequestBuilder decide(long id, boolean approve) {
        return mvc.post()
            .uri("/api/staff/approvals/" + id)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"approve\":" + approve + ",\"note\":\"Sorry!\"}");
    }

}
