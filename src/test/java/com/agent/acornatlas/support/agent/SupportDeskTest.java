package com.agent.acornatlas.support.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static com.agent.acornatlas.support.testing.HazelScript.says;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import com.agent.acornatlas.support.testing.OfflineSpringBootTest;
import com.agent.acornatlas.support.transcript.Author;
import com.agent.acornatlas.support.transcript.TranscriptRepository;
import com.agent.acornatlas.support.transcript.entity.TranscriptEntry;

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

    @Autowired
    TranscriptRepository transcript;

    @Autowired
    org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor toolErrors;

    @Autowired
    org.springframework.ai.chat.client.ChatClient.Builder chatClientBuilder;

    @Test
    void toolErrorsForTheModelReplaceSpringAisDefault() {
        assertThat(toolErrors).as("the autoconfigured processor backs off")
            .isInstanceOf(ToolErrorsForTheModel.class);
    }

    /** Through the autoconfigured ChatClient tool loop, as Hazel's client is built. */
    @Test
    void anUnexpectedToolErrorReachesTheModelAsTheFixedLine() {
        chatModel.replyWithToolCall("lookUpStock", "{}").reply("Sorry, I can't check that right now.");

        String reply = chatClientBuilder.clone()
            .defaultTools(new FailingTool())
            .build()
            .prompt()
            .user("Is Tiny Engineers in stock?")
            .call()
            .content();

        assertThat(reply).isEqualTo("Sorry, I can't check that right now.");
        assertThat(lastToolResponses()).singleElement()
            .asString()
            .contains(ToolErrorsForTheModel.UNEXPECTED)
            .doesNotContain("jdbc", "STOCK");
    }

    static class FailingTool {

        @org.springframework.ai.tool.annotation.Tool(description = "Look up stock")
        public String lookUpStock() {
            throw new IllegalStateException("jdbc:h2:file:./data/acorn: Table \"STOCK\" not found");
        }

    }

    @Test
    void sceneOneLooksUpTheOrderAndItsShipment() {
        int promptsBefore = chatModel.getPrompts().size();
        chatModel.replyWithToolCall("findOrders", "{}")
            .replyWithToolCall("trackShipment", "{\"orderId\":\"AA-1042\"}")
            .reply(says("Your order AA-1042 is with Parcelway and should arrive in two days."));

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
        chatModel.replyWithToolCall("findOrders", "{}").reply(says("You have one order on its way."));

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
            .reply(says("I can't find that order on your account."));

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
        assertThat(transcript.list("desk-maya-3")).filteredOn(entry -> entry.author() == Author.SYSTEM)
            .singleElement()
            .extracting(TranscriptEntry::text)
            .asString()
            .startsWith("Hazel's run failed: Hazel reached the tool call limit (run ");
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

    @Test
    void anEmptyAnswerAfterTheToolsIsAskedAgainOnce() {
        int promptsBefore = chatModel.getPrompts().size();
        chatModel.replyWithToolCall("findOrders", "{}")
            .reply("")
            .reply(says("Your order AA-1042 is on its way."));

        ChatTurn turn = supportDesk.handle("desk-maya-empty", "maya", "Where is my order?");

        assertThat(turn.reply()).isEqualTo("Your order AA-1042 is on its way.");
        assertThat(turn.toolCalls()).extracting(ToolCallRecord::name).containsExactly("findOrders");
        assertThat(chatModel.getPrompts()).as("tool call, empty answer, retry").hasSize(promptsBefore + 3);
        assertThat(chatModel.getPrompts().get(promptsBefore + 2).getInstructions())
            .as("the retry repeats the same call")
            .isEqualTo(chatModel.getPrompts().get(promptsBefore + 1).getInstructions());
    }

    @Test
    void twoEmptyAnswersGiveTheFixedLine() {
        int promptsBefore = chatModel.getPrompts().size();
        chatModel.replyWithToolCall("findOrders", "{}").reply("").reply("");

        ChatTurn turn = supportDesk.handle("desk-maya-empty-2", "maya", "Where is my order?");

        assertThat(turn.reply()).isEqualTo(SupportDesk.TROUBLE_REPLY);
        assertThat(chatModel.getPrompts()).as("tool call, empty answer, one retry only").hasSize(promptsBefore + 3);
    }

    /** Without thinking the model would skip the lookup and answer on no data. */
    @Test
    void anEmptyAnswerBeforeAnyToolResultIsNotAskedAgain() {
        int promptsBefore = chatModel.getPrompts().size();
        chatModel.reply("");

        ChatTurn turn = supportDesk.handle("desk-maya-empty-3", "maya", "Where is my order?");

        assertThat(turn.reply()).isEqualTo(SupportDesk.TROUBLE_REPLY);
        assertThat(chatModel.getPrompts()).as("no retry").hasSize(promptsBefore + 1);
    }

    @Test
    void aGoodAnswerIsNotAskedAgain() {
        int promptsBefore = chatModel.getPrompts().size();
        chatModel.replyWithToolCall("findOrders", "{}").reply(says("You have two orders."));

        supportDesk.handle("desk-maya-good", "maya", "What did I order?");

        assertThat(chatModel.getPrompts()).as("tool call and answer, no retry").hasSize(promptsBefore + 2);
    }

    @Test
    void theTranscriptHasTheCustomerMessageAndHazelsReplyWithHerToolCalls() {
        chatModel.replyWithToolCall("findOrders", "{}").reply(says("You have two orders."));

        supportDesk.handle("desk-transcript", "maya", "What did I order?");

        assertThat(transcript.list("desk-transcript")).satisfiesExactly(customer -> {
            assertThat(customer.author()).isEqualTo(Author.CUSTOMER);
            assertThat(customer.text()).isEqualTo("What did I order?");
            assertThat(customer.metadata()).isNull();
        }, hazel -> {
            assertThat(hazel.author()).isEqualTo(Author.HAZEL);
            assertThat(hazel.text()).isEqualTo("You have two orders.");
            assertThat(hazel.metadata().path("toolCalls").path(0).path("name").asString()).isEqualTo("findOrders");
        });
    }

    @Test
    void aFailedRunIsRecordedAsASystemEntryBeforeTheFixedLine() {
        chatModel.failure("model down");

        supportDesk.handle("desk-failed", "maya", "Hello?");

        assertThat(transcript.list("desk-failed")).extracting(TranscriptEntry::author)
            .containsExactly(Author.CUSTOMER, Author.SYSTEM, Author.HAZEL);
        assertThat(transcript.list("desk-failed")).satisfiesExactly(
                customer -> assertThat(customer.text()).isEqualTo("Hello?"),
                system -> assertThat(system.text()).startsWith("Hazel's run failed: an unexpected error (run ")
                    .endsWith("; details in the server log)")
                    .as("never the exception's own text")
                    .doesNotContain("model down", "IllegalStateException"),
                hazel -> assertThat(hazel.text()).isEqualTo(SupportDesk.TROUBLE_REPLY));
    }

    @Test
    void aSecondMessageWhileHazelIsAnsweringIsRefused() throws Exception {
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
        CompletableFuture<ChatTurn> first = CompletableFuture
            .supplyAsync(() -> supportDesk.handle("desk-busy", "maya", "Please hold on"));
        assertThat(modelCalled.await(10, TimeUnit.SECONDS)).isTrue();

        assertThatExceptionOfType(SessionBusyException.class)
            .isThrownBy(() -> supportDesk.handle("desk-busy", "maya", "Are you there?"));

        release.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS).reply()).isEqualTo("Thanks for waiting.");
        // Free again once the first run is done
        chatModel.reply(says("Yes, I'm here."));
        assertThat(supportDesk.handle("desk-busy", "maya", "Are you there?").reply()).isEqualTo("Yes, I'm here.");
    }

    @Test
    void theSystemEntryNamesTheKindOfFailureNeverTheExceptionText() {
        assertThat(SupportDesk.describe(new IllegalStateException("jdbc:h2:file:./data/acorn SELECT * FROM refund")))
            .isEqualTo("an unexpected error");
        assertThat(SupportDesk.describe(new IllegalStateException()))
            .isEqualTo("an unexpected error");
        assertThat(SupportDesk.describe(new ToolLimitGuardAdvisor.ToolCallLimitReachedException("limit")))
            .isEqualTo("Hazel reached the tool call limit");
        assertThat(SupportDesk.describe(new SupportDesk.EmptyAnswerException()))
            .isEqualTo("Hazel's answer was empty or couldn't be read");
        assertThat(SupportDesk.describe(new RuntimeException(new tools.jackson.core.exc.StreamReadException(null, "Unexpected character"))))
            .isEqualTo("Hazel's answer was empty or couldn't be read");
        assertThat(SupportDesk.describe(new IllegalStateException("run failed",
                new ResourceAccessException("I/O error on POST request for \"http://ollama:11434/api/chat\"",
                        new SocketTimeoutException("Read timed out")))))
            .as("found in the cause chain")
            .isEqualTo("the model didn't answer in time or couldn't be reached");
        assertThat(SupportDesk.describe(new RuntimeException(new ConnectException("Connection refused"))))
            .isEqualTo("the model didn't answer in time or couldn't be reached");
        assertThat(SupportDesk.describe(HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR,
                "model 'qwen3:1.7b' not found", HttpHeaders.EMPTY, new byte[0], null)))
            .isEqualTo("the model service returned an error");
        assertThat(SupportDesk.describe(new RuntimeException(new org.springframework.ai.retry.NonTransientAiException(
                "HTTP 404 - {\"error\":\"model not found\"}"))))
            .as("how OllamaApi reports an HTTP error")
            .isEqualTo("the model service returned an error");
        assertThat(SupportDesk.describe(new org.springframework.ai.retry.TransientAiException("HTTP 503")))
            .isEqualTo("the model service returned an error");
    }

    @Test
    void anEmptyRunIsRecordedAsAnEmptyAnswer() {
        chatModel.replyWithToolCall("findOrders", "{}").reply("").reply("");

        supportDesk.handle("desk-empty-note", "maya", "Where is my order?");

        assertThat(transcript.list("desk-empty-note")).filteredOn(entry -> entry.author() == Author.SYSTEM)
            .singleElement()
            .extracting(TranscriptEntry::text)
            .asString()
            .startsWith("Hazel's run failed: Hazel's answer was empty or couldn't be read (run ");
    }

    @Test
    void aToolRefusalIsShownButAnyOtherToolErrorIsNot() {
        assertThat(ToolCallRecorder.failure(new RuntimeException("wrapped", new ToolRefusal("orderId is missing"))))
            .isEqualTo("failed: orderId is missing");
        assertThat(ToolCallRecorder.failure(new IllegalStateException("This chat has no customer")))
            .isEqualTo(ToolCallRecorder.UNEXPECTED_FAILURE);
        assertThat(ToolCallRecorder.failure(new RuntimeException("Table \"ORDERS\" not found; SQL statement")))
            .isEqualTo(ToolCallRecorder.UNEXPECTED_FAILURE);
    }

    @Test
    void aRefusedToolCallShowsTheRefusalInThePanel() {
        chatModel.replyWithToolCall("trackShipment", "{\"carrier\":\"USPS\"}")
            .reply(says("Let me look that up properly."));

        ChatTurn turn = supportDesk.handle("desk-refusal", "maya", "Where is my order?");

        assertThat(turn.toolCalls()).singleElement()
            .extracting(ToolCallRecord::result)
            .isEqualTo("failed: " + HazelTools.MISSING_ORDER_ID);
        assertThat(lastToolResponses()).as("the model gets the same hint")
            .anySatisfy(text -> assertThat(text).contains(HazelTools.MISSING_ORDER_ID));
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
