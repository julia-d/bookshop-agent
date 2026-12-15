package com.bookshop.support.agent.desk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import com.bookshop.support.agent.advisor.ToolLimitGuardAdvisor;

class SupportDeskUtilTest {

    @Test
    void anEmptyOrBlankAnswerIsAFailedRun() {
        assertThat(SupportDeskUtil.requireText("Hello Maya.")).isEqualTo("Hello Maya.");
        assertThatThrownBy(() -> SupportDeskUtil.requireText(null)).isInstanceOf(EmptyAnswerException.class);
        assertThatThrownBy(() -> SupportDeskUtil.requireText(" \n")).isInstanceOf(EmptyAnswerException.class);
    }

    @Test
    void metadataLeavesOutWhatTheRunDidntHave() {
        assertThat(SupportDeskUtil.metadata(List.of(), null, null)).containsOnlyKeys("toolCalls");
        assertThat(SupportDeskUtil.metadata(List.of(), null, 7L)).containsEntry("approvalId", 7L)
            .doesNotContainKey("triage");
    }

    @Test
    void theSystemEntryNamesTheKindOfFailureNeverTheExceptionText() {
        assertThat(SupportDeskUtil.describe(new IllegalStateException("jdbc:h2:file:./data/bookshop SELECT * FROM refund")))
            .isEqualTo("an unexpected error");
        assertThat(SupportDeskUtil.describe(new IllegalStateException()))
            .isEqualTo("an unexpected error");
        assertThat(SupportDeskUtil.describe(new ToolLimitGuardAdvisor.ToolCallLimitReachedException("limit")))
            .isEqualTo("the support assistant reached the tool call limit");
        assertThat(SupportDeskUtil.describe(new EmptyAnswerException()))
            .isEqualTo("the support assistant's answer was empty or couldn't be read");
        assertThat(SupportDeskUtil.describe(new RuntimeException(new tools.jackson.core.exc.StreamReadException(null, "Unexpected character"))))
            .isEqualTo("the support assistant's answer was empty or couldn't be read");
        assertThat(SupportDeskUtil.describe(new IllegalStateException("run failed",
                new ResourceAccessException("I/O error on POST request for \"http://ollama:11434/api/chat\"",
                        new SocketTimeoutException("Read timed out")))))
            .as("found in the cause chain")
            .isEqualTo("the model didn't answer in time or couldn't be reached");
        assertThat(SupportDeskUtil.describe(new RuntimeException(new ConnectException("Connection refused"))))
            .isEqualTo("the model didn't answer in time or couldn't be reached");
        assertThat(SupportDeskUtil.describe(HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR,
                "model 'qwen3:1.7b' not found", HttpHeaders.EMPTY, new byte[0], null)))
            .isEqualTo("the model service returned an error");
        assertThat(SupportDeskUtil.describe(new RuntimeException(new org.springframework.ai.retry.NonTransientAiException(
                "HTTP 404 - {\"error\":\"model not found\"}"))))
            .as("how OllamaApi reports an HTTP error")
            .isEqualTo("the model service returned an error");
        assertThat(SupportDeskUtil.describe(new org.springframework.ai.retry.TransientAiException("HTTP 503")))
            .isEqualTo("the model service returned an error");
    }

}
