package com.agent.acornatlas.support.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

@OfflineSpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class ChatControllerTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ScriptedChatModel chatModel;

    @Test
    void postReturnsHazelsReplyAndHerToolCalls() {
        chatModel.replyWithToolCall("findOrders", "{}").reply("You have two orders.");

        assertThat(mvc.post()
            .uri("/api/chat/http-maya")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"What did I order?\"}"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.messages[0].author", author -> assertThat(author).isEqualTo("HAZEL"))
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
            .hasStatus(400);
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
        chatModel.reply("Hello Maya.");
        assertThat(mvc.post()
            .uri("/api/chat/http-owned")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Hi\"}"))
            .hasStatusOk();

        assertThat(mvc.post()
            .uri("/api/chat/http-owned")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"priya\",\"text\":\"Hi\"}"))
            .hasStatus(409);
    }

    @Test
    void aTooLongSessionIdIsABadRequest() {
        assertThat(mvc.post()
            .uri("/api/chat/" + "s".repeat(65))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\":\"maya\",\"text\":\"Hi\"}"))
            .hasStatus(400);
    }

}
