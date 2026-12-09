package com.agent.acornatlas.support.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

/**
 * One customer message through the whole agent run, with a scripted chat model.
 */
@OfflineSpringBootTest
@DirtiesContext
class SupportDeskTest {

    @Autowired
    SupportDesk supportDesk;

    @Autowired
    ScriptedChatModel chatModel;

    @Test
    void sceneOneLooksUpTheOrderAndItsShipment() {
        int promptsBefore = chatModel.getPrompts().size();
        chatModel.replyWithToolCall("findOrders", "{}")
            .replyWithToolCall("trackShipment", "{\"orderId\":\"AA-1042\"}")
            .reply("Your order AA-1042 is with Parcelway and should arrive in two days.");

        ChatTurn turn = supportDesk.handle("desk-maya", "maya", "Where is my order? It's been a week.");

        assertThat(turn.reply()).isEqualTo("Your order AA-1042 is with Parcelway and should arrive in two days.");
        assertThat(turn.toolCalls()).extracting(ToolCallRecord::name).containsExactly("findOrders", "trackShipment");
        assertThat(turn.toolCalls().get(0).result()).contains("AA-1042", "AA-1043").doesNotContain("AA-1044");
        assertThat(turn.toolCalls().get(1).arguments()).contains("AA-1042");
        assertThat(turn.toolCalls().get(1).result()).contains("Parcelway", "PW-88231407");
        // Hazel's system prompt goes with the model call
        List<Message> firstPrompt = chatModel.getPrompts().get(promptsBefore).getInstructions();
        assertThat(firstPrompt).filteredOn(SystemMessage.class::isInstance)
            .singleElement()
            .extracting(Message::getText)
            .asString()
            .contains("You are Hazel Finch");
    }

    @Test
    void theCustomerComesFromTheSessionNotTheModel() {
        chatModel.replyWithToolCall("findOrders", "{}").reply("You have one order on its way.");

        ChatTurn turn = supportDesk.handle("desk-priya", "priya", "What did I order?");

        assertThat(turn.toolCalls()).singleElement()
            .extracting(ToolCallRecord::result)
            .asString()
            .contains("AA-1045")
            .doesNotContain("AA-1042");
    }

    @Test
    void anotherCustomersOrderIsRefusedToTheModel() {
        chatModel.replyWithToolCall("trackShipment", "{\"orderId\":\"AA-1045\"}")
            .reply("I can't find that order on your account.");

        ChatTurn turn = supportDesk.handle("desk-maya-2", "maya", "Where is order AA-1045?");

        assertThat(turn.reply()).isEqualTo("I can't find that order on your account.");
        assertThat(lastToolResponses()).anySatisfy(text -> assertThat(text).contains("No order AA-1045"));
    }

    @Test
    void aSixthCallOfOneToolEndsTheRunWithTheFixedLine() {
        // Exactly six calls: the sixth breaks the limit, so no scripted reply is left over.
        for (int i = 0; i < 6; i++) {
            chatModel.replyWithToolCall("trackShipment", "{\"orderId\":\"AA-1042\"}");
        }

        ChatTurn turn = supportDesk.handle("desk-maya-3", "maya", "Where is AA-1042? Check again and again.");

        assertThat(turn.reply()).isEqualTo(SupportDesk.TROUBLE_REPLY);
        assertThat(turn.toolCalls()).hasSize(5);
    }

    @Test
    void aThirteenthToolCallEndsTheRunWithTheFixedLine() {
        // 13 calls, no tool over 5: the 13th breaks the total limit, nothing is left over.
        for (int i = 0; i < 5; i++) {
            chatModel.replyWithToolCall("findOrders", "{}");
            chatModel.replyWithToolCall("trackShipment", "{\"orderId\":\"AA-1042\"}");
        }
        for (int i = 0; i < 3; i++) {
            chatModel.replyWithToolCall("searchFaq", "{\"question\":\"returns\"}");
        }

        ChatTurn turn = supportDesk.handle("desk-maya-5", "maya", "Check everything, many times.");

        assertThat(turn.reply()).isEqualTo(SupportDesk.TROUBLE_REPLY);
        assertThat(turn.toolCalls()).hasSize(12);
    }

    @Test
    void aFailedModelCallGivesTheFixedLine() {
        chatModel.failure("model down");

        ChatTurn turn = supportDesk.handle("desk-maya-4", "maya", "Hello?");

        assertThat(turn.reply()).isEqualTo(SupportDesk.TROUBLE_REPLY);
        assertThat(turn.toolCalls()).isEmpty();
    }

    private List<String> lastToolResponses() {
        return chatModel.lastPrompt()
            .getInstructions()
            .stream()
            .filter(ToolResponseMessage.class::isInstance)
            .flatMap(message -> ((ToolResponseMessage) message).getResponses().stream())
            .map(ToolResponseMessage.ToolResponse::responseData)
            .toList();
    }

}
