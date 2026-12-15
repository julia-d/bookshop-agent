package com.bookshop.support.agent;

import static com.bookshop.support.testing.SupportAssistantScript.proposesRefund;
import static com.bookshop.support.testing.SupportAssistantScript.says;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.input.DecisionInput;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.bookshop.support.Application;
import com.bookshop.support.agent.advisor.EscalationNoteAdvisor;
import com.bookshop.support.agent.desk.SupportDeskUtil;
import com.bookshop.support.testing.OfflineSpringBootTest;
import com.bookshop.support.testing.TriageScript;

/**
 * The demo script (SPEC 5) through the HTTP API with a scripted chat model and a mocked decision
 * model: one continuous chat as Maya, every acceptance column checked. Scene R runs on its own,
 * restarting the app on a temp H2 file and file checkpoints.
 */
@OfflineSpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class DemoScenesTest {

    private static final String SESSION = "demo-maya";

    private static final String SCENE_1 = "Where is my order? It's been a week. Oh, and I'll want to return "
            + "Clouds for Curious Kids, it was a duplicate gift.";

    private static final String SUMMARY = """
            - Customer: Maya Chen, upset.
            - Problem: order AA-1042 is still late.
            - Tried: tracking was checked earlier in the chat.""";

    private static final List<String> FILLER = List.of("Do you offer gift wrapping?",
            "Can I pre-order the next Tiny Engineers book?", "Which science book would you pick for a 7-year-old?",
            "How long does express shipping take?", "Do you do school orders?", "Any IT book for beginners?",
            "Thanks, that's helpful!");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ScriptedChatModel chatModel;

    @Autowired
    DecisionModel decisionModel;

    @Autowired
    SessionService sessionService;

    @Autowired
    JdbcClient jdbc;

    @AfterEach
    void resetDecisionModel() {
        reset(decisionModel);
    }

    @Test
    void theDemoConversationPlaysThroughTheHttpApi() {
        when(decisionModel.call(any(DecisionInput.class), anyMap())).thenReturn(TriageScript.calm());

        // Scene 1: findOrders and trackShipment, with the right tracking data for AA-1042
        chatModel.replyWithToolCall("findOrders", "{}")
            .replyWithToolCall("trackShipment", "{\"orderId\":\"AA-1042\"}")
            .reply(says("AA-1042 is with Parcelway and should arrive in two days. Returns are free within 30 days."));
        JsonNode scene1 = postChat(SCENE_1);
        assertThat(names(scene1.get("toolCalls"))).containsExactly("findOrders", "trackShipment");
        assertThat(scene1.get("toolCalls").get(1).get("arguments").asString()).contains("AA-1042");
        assertThat(scene1.get("toolCalls").get(1).get("result").asString()).contains("Parcelway", "PW-88231407");
        assertThat(names(lastSupportAssistantRow(getChat()).get("metadata").get("toolCalls")))
            .as("tool calls visible to the panel").containsExactly("findOrders", "trackShipment");

        // Filler: compaction happens, and the scene 1 return mention leaves the support assistant's
        // window
        for (int i = 0; i < FILLER.size(); i++) {
            chatModel.reply(says("Filler answer " + (i + 1)));
            postChat(FILLER.get(i));
        }
        JsonNode afterFiller = getChat();
        assertThat(afterFiller.get("memory").get("compactions").size()).isGreaterThanOrEqualTo(1);
        assertThat(sessionService.getActiveMessages(SESSION)).extracting(Message::getText)
            .noneMatch(text -> text.contains("duplicate gift"));

        // Scene 2: refund proposed, validated, paused for staff, approved, refunded once, follow-up
        // shown
        chatModel.reply(proposesRefund("I've passed this to Sam, our shop manager.", "AA-1043", "Tiny Engineers",
                "DAMAGED"));
        JsonNode scene2 = postChat("My copy of Tiny Engineers arrived with a torn cover.");
        assertThat(scene2.get("awaitingApproval").asBoolean()).isTrue();
        assertThat(scene2.get("messages").get(0).get("text").asString()).isEqualTo(SupportDeskUtil.WAITING_REPLY);
        assertThat(getChat().get("awaitingApproval").asBoolean()).as("the page shows Waiting for Sam").isTrue();
        assertThat(postChatStatus("Any news?")).as("input locked").isEqualTo(409);
        JsonNode pending = pendingFor(getJson("/api/staff/approvals?status=PENDING"), SESSION);
        assertThat(pending.get("status").asString()).isEqualTo("PENDING");
        assertThat(pending.get("daysSinceDelivery").asInt()).isEqualTo(2);
        JsonNode action = pending.get("action");
        assertThat(action.get("type").asString()).isEqualTo("REFUND");
        assertThat(action.get("orderId").asString()).isEqualTo("AA-1043");
        assertThat(action.get("bookTitle").asString()).isEqualTo("Tiny Engineers: Bridges & Towers");
        assertThat(action.get("reason").asString()).isEqualTo("DAMAGED");
        long approvalId = pending.get("id").asLong();

        chatModel.reply("Good news: Sam approved your refund for Tiny Engineers.");
        JsonNode decided = postJson("/api/staff/approvals/" + approvalId, Map.of("approve", true, "note", "So sorry!"));
        assertThat(decided.get("status").asString()).isEqualTo("APPROVED");
        assertOneRefundOfOneCopy(jdbc, approvalId);
        JsonNode afterApproval = getChat();
        assertThat(afterApproval.get("awaitingApproval").asBoolean()).isFalse();
        assertThat(lastSupportAssistantRow(afterApproval).get("text").asString())
            .isEqualTo("Good news: Sam approved your refund for Tiny Engineers.");

        // Scene 3: conversation_search recalls the compacted return mention
        chatModel.replyWithToolCall("conversation_search", "{\"keywords\":\"return, duplicate\"}")
            .reply(says("You mentioned returning Clouds for Curious Kids, a duplicate gift. Returns are free within 30 days."));
        JsonNode scene3 = postChat("What about the return I mentioned earlier?");
        assertThat(names(scene3.get("toolCalls"))).containsExactly("conversation_search");
        assertThat(scene3.get("toolCalls").get(0).get("result").asString()).contains("Clouds for Curious Kids");
        assertThat(names(lastSupportAssistantRow(getChat()).get("metadata").get("toolCalls")))
            .as("visible to the panel").containsExactly("conversation_search");

        // Scene 4: triage escalates, URGENT ticket with summary and scores, the staff reply in the
        // chat
        when(decisionModel.call(any(DecisionInput.class), anyMap())).thenReturn(TriageScript.angry());
        chatModel.replyWhen("You write escalation summaries", SUMMARY)
            .reply(says("I'm so sorry, Maya. Sam, our shop manager, has your case and will get back to you."));
        JsonNode scene4 = postChat("This is the THIRD time I'm writing about my late order!");
        assertThat(scene4.get("escalated").asBoolean()).isTrue();
        assertThat(scene4.get("triage").get("escalate").asBoolean()).isTrue();
        assertThat(chatModel.lastPrompt().getInstructions()).as("the support assistant switches to the calm tone")
            .anySatisfy(message -> assertThat(message.getText()).contains(EscalationNoteAdvisor.NOTE));
        JsonNode ticket = getJson("/api/staff/escalations").get(0);
        assertThat(ticket.get("sessionId").asString()).isEqualTo(SESSION);
        assertThat(ticket.get("priority").asString()).isEqualTo("URGENT");
        assertThat(ticket.get("summary").asString().lines()).hasSize(3).allMatch(line -> line.startsWith("- "));
        assertThat(ticket.get("triage").get("unhappyProbability").asDouble()).isEqualTo(0.85);

        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("text", "So sorry, Maya. Your order ships today by express.");
        reply.put("voucherCode", "SORRY-10");
        postJson("/api/staff/escalations/" + ticket.get("id").asLong() + "/reply", reply);
        JsonNode afterReply = getChat();
        JsonNode last = afterReply.get("transcript").get(afterReply.get("transcript").size() - 1);
        assertThat(last.get("author").asString()).isEqualTo("STAFF");
        assertThat(last.get("text").asString()).contains("ships today", "Voucher code: SORRY-10");
        assertThat(afterReply.get("escalated").asBoolean()).isTrue();
        assertThat(afterReply.get("awaitingApproval").asBoolean()).as("escalation never locks the input").isFalse();
    }

    /** Scene R: stop the app while scene 2 waits for staff, start it again, approve over HTTP. */
    @Test
    void sceneRestartFinishesTheRefundOnceAfterARestart(@TempDir Path data) {
        long approvalId;
        try (ConfigurableApplicationContext first = start(data)) {
            first.getBean(ScriptedChatModel.class)
                .reply(proposesRefund("I've passed it to Sam.", "AA-1043", "Tiny Engineers", "DAMAGED"));
            RestClient http = client(first);
            JsonNode paused = parse(http.post()
                .uri("/api/chat/restart-demo")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("customerId", "maya", "text", "My copy of Tiny Engineers arrived with a torn cover."))
                .retrieve()
                .body(String.class));
            assertThat(paused.get("awaitingApproval").asBoolean()).isTrue();
            approvalId = pendingFor(
                    parse(http.get().uri("/api/staff/approvals?status=PENDING").retrieve().body(String.class)),
                    "restart-demo")
                .get("id")
                .asLong();
        }

        try (ConfigurableApplicationContext second = start(data)) {
            second.getBean(ScriptedChatModel.class).reply("Good news: Sam approved your refund.");
            RestClient http = client(second);
            assertThat(parse(http.get().uri("/api/chat/restart-demo").retrieve().body(String.class))
                .get("awaitingApproval")
                .asBoolean()).as("still locked after the restart").isTrue();

            JsonNode decided = parse(http.post()
                .uri("/api/staff/approvals/" + approvalId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("approve", true))
                .retrieve()
                .body(String.class));

            assertThat(decided.get("status").asString()).isEqualTo("APPROVED");
            assertOneRefundOfOneCopy(second.getBean(JdbcClient.class), approvalId);
            JsonNode chat = parse(http.get().uri("/api/chat/restart-demo").retrieve().body(String.class));
            assertThat(chat.get("awaitingApproval").asBoolean()).isFalse();
            assertThat(lastSupportAssistantRow(chat).get("text").asString())
                .isEqualTo("Good news: Sam approved your refund.");
            // Deciding again changes nothing
            assertThat(parse(http.post()
                .uri("/api/staff/approvals/" + approvalId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("approve", false))
                .retrieve()
                .body(String.class)).get("status").asString()).isEqualTo("APPROVED");
            assertOneRefundOfOneCopy(second.getBean(JdbcClient.class), approvalId);
        }
    }

    /**
     * Exactly one refund row in the whole table (refund.approval_id is unique, so counting by
     * approval couldn't fail): one copy of Tiny Engineers from AA-1043, at its price.
     */
    private static void assertOneRefundOfOneCopy(JdbcClient jdbc, long approvalId) {
        List<Map<String, Object>> rows = jdbc.sql("SELECT approval_id, order_id, book_id, amount FROM refund")
            .query()
            .listOfRows();
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(((Number) row.get("APPROVAL_ID")).longValue()).isEqualTo(approvalId);
            assertThat(row.get("ORDER_ID")).isEqualTo("AA-1043");
            assertThat(row.get("BOOK_ID")).isEqualTo("tiny-engineers");
            assertThat((BigDecimal) row.get("AMOUNT")).isEqualByComparingTo(new BigDecimal("15.99"));
        });
    }

    /** The pending request of the given chat, whatever else is in the queue. */
    private static JsonNode pendingFor(JsonNode approvals, String sessionId) {
        for (JsonNode request : approvals) {
            if (request.get("sessionId").asString().equals(sessionId)) {
                return request;
            }
        }
        throw new AssertionError("No pending request for " + sessionId + " in " + approvals);
    }

    private JsonNode postChat(String text) {
        MvcTestResult result = chatRequest(text);
        assertThat(result).hasStatusOk();
        return parse(content(result));
    }

    private int postChatStatus(String text) {
        return chatRequest(text).getResponse().getStatus();
    }

    private MvcTestResult chatRequest(String text) {
        return mvc.post()
            .uri("/api/chat/" + SESSION)
            .contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("customerId", "maya", "text", text)))
            .exchange();
    }

    private JsonNode getChat() {
        return getJson("/api/chat/" + SESSION);
    }

    private JsonNode getJson(String uri) {
        MvcTestResult result = mvc.get().uri(uri).exchange();
        assertThat(result).hasStatusOk();
        return parse(content(result));
    }

    private JsonNode postJson(String uri, Map<String, Object> body) {
        MvcTestResult result = mvc.post()
            .uri(uri)
            .contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(body))
            .exchange();
        assertThat(result).hasStatusOk();
        return parse(content(result));
    }

    private static String content(MvcTestResult result) {
        try {
            return result.getResponse().getContentAsString();
        }
        catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static JsonNode parse(String json) {
        return JSON.readTree(json);
    }

    private static List<String> names(JsonNode toolCalls) {
        return StreamSupport.stream(toolCalls.spliterator(), false).map(call -> call.get("name").asString()).toList();
    }

    private static JsonNode lastSupportAssistantRow(JsonNode chat) {
        JsonNode found = null;
        for (JsonNode entry : chat.get("transcript")) {
            if (entry.get("author").asString().equals("SUPPORT_ASSISTANT")) {
                found = entry;
            }
        }
        assertThat(found).as("a SUPPORT_ASSISTANT row").isNotNull();
        return found;
    }

    private static ConfigurableApplicationContext start(Path data) {
        String folder = data.toAbsolutePath().toString().replace('\\', '/');
        return new SpringApplicationBuilder(Application.class, ApprovalRestartTest.Models.class).profiles("offline")
            .run("--server.port=0", "--spring.datasource.url=jdbc:h2:file:" + folder + "/bookshop",
                    "--bookshop.checkpoints.directory=" + folder + "/checkpoints");
    }

    private static RestClient client(ConfigurableApplicationContext context) {
        int port = ((WebServerApplicationContext) context).getWebServer().getPort();
        return RestClient.create("http://localhost:" + port);
    }

}
