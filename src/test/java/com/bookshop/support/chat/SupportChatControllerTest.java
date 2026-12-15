package com.bookshop.support.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static com.bookshop.support.testing.SupportAssistantScript.says;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.bookshop.support.testing.OfflineSpringBootTest;

@OfflineSpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class SupportChatControllerTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ScriptedChatModel chatModel;

    @Test
    void postReturnsTheSupportAssistantReplyAndItsToolCalls() {
        chatModel.replyWithToolCall("findOrders", "{}").reply(says("You have two orders."));

        assertThat(mvc.post()
            .uri("/api/chat/http-maya")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"What did I order?\"}"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.messages[0].author", author -> assertThat(author).isEqualTo("SUPPORT_ASSISTANT"))
            .hasPathSatisfying("$.messages[0].text", text -> assertThat(text).isEqualTo("You have two orders."))
            .hasPathSatisfying("$.toolCalls[0].name", name -> assertThat(name).isEqualTo("findOrders"))
            .hasPathSatisfying("$.awaitingApproval", value -> assertThat(value).isEqualTo(false))
            .hasPathSatisfying("$.escalated", value -> assertThat(value).isEqualTo(false));
    }

    @Test
    void unknownCustomerIsABadRequest() {
        assertThat(mvc.post()
            .uri("/api/chat/http-nobody")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"nobody\",\"text\":\"Hi\"}"))
            .hasStatus(400)
            .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
            .bodyJson()
            .hasPathSatisfying("$.code", code -> assertThat(code).isEqualTo("validation-failed"))
            .hasPathSatisfying("$.errors[0].field", field -> assertThat(field).isEqualTo("customerId"))
            .hasPathSatisfying("$.errors[0].message", message -> assertThat(message).isEqualTo("unknown customer"));
    }

    @Test
    void blankTextIsABadRequest() {
        assertThat(mvc.post()
            .uri("/api/chat/http-maya-2")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\" \"}"))
            .hasStatus(400);
    }

    @Test
    void aSessionOfAnotherCustomerIsAConflict() {
        chatModel.reply(says("Hello Maya."));
        assertThat(mvc.post()
            .uri("/api/chat/http-owned")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Hi\"}"))
            .hasStatusOk();

        assertThat(mvc.post()
            .uri("/api/chat/http-owned")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"priya\",\"text\":\"Hi\"}"))
            .hasStatus(409)
            .bodyJson()
            .hasPathSatisfying("$.code", code -> assertThat(code).isEqualTo("session-customer-mismatch"));
    }

    @Test
    void getReturnsTheTranscriptAndTheMemoryStats() {
        chatModel.reply(says("Hello Maya, how can I help?"));
        assertThat(mvc.post()
            .uri("/api/chat/http-get")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Hi\"}"))
            .hasStatusOk();

        assertThat(mvc.get().uri("/api/chat/http-get")).hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.transcript[*].author", authors -> assertThat(authors).asList()
                .containsExactly("CUSTOMER", "SUPPORT_ASSISTANT"))
            .hasPathSatisfying("$.transcript[1].text", text -> assertThat(text).isEqualTo("Hello Maya, how can I help?"))
            .hasPathSatisfying("$.memory.eventCount", count -> assertThat(count).isEqualTo(2))
            .hasPathSatisfying("$.memory.compactions", compactions -> assertThat(compactions).asList().isEmpty())
            .hasPathSatisfying("$.awaitingApproval", value -> assertThat(value).isEqualTo(false))
            .hasPathSatisfying("$.escalated", value -> assertThat(value).isEqualTo(false));
    }

    @Test
    void getOfAnUnknownSessionIsAnEmptyChat() {
        assertThat(mvc.get().uri("/api/chat/http-never-used")).hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.transcript", transcript -> assertThat(transcript).asList().isEmpty())
            .hasPathSatisfying("$.memory.eventCount", count -> assertThat(count).isEqualTo(0));
    }

    @Test
    void aMessageWhileTheSupportAssistantIsAnsweringIsAConflict() throws Exception {
        CountDownLatch modelCalled = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        chatModel.replyWhen("Please hold on", () -> {
            modelCalled.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            }
            catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return new AssistantMessage(says("Thanks for waiting."));
        });
        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> assertThat(mvc.post()
            .uri("/api/chat/http-busy")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Please hold on\"}"))
            .hasStatusOk());
        assertThat(modelCalled.await(10, TimeUnit.SECONDS)).isTrue();

        assertThat(mvc.post()
            .uri("/api/chat/http-busy")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Hello?\"}"))
            .hasStatus(409)
            .bodyJson()
            .hasPathSatisfying("$.code", code -> assertThat(code).isEqualTo("session-busy"));

        release.countDown();
        first.get(10, TimeUnit.SECONDS);
    }

    @Test
    void aTooLongSessionIdIsABadRequest() {
        assertThat(mvc.post()
            .uri("/api/chat/" + "s".repeat(65))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Hi\"}"))
            .hasStatus(400)
            .bodyJson()
            .hasPathSatisfying("$.errors[0].field", field -> assertThat(field).isEqualTo("sessionId"));
    }

}
