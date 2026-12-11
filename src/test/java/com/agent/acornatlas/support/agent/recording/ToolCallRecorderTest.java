package com.agent.acornatlas.support.agent.recording;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.agent.acornatlas.support.agent.tool.ToolRefusal;

class ToolCallRecorderTest {

    @Test
    void aToolRefusalIsShownButAnyOtherToolErrorIsNot() {
        assertThat(ToolCallRecorder.failure(new RuntimeException("wrapped", new ToolRefusal("orderId is missing"))))
            .isEqualTo("failed: orderId is missing");
        assertThat(ToolCallRecorder.failure(new IllegalStateException("This chat has no customer")))
            .isEqualTo(ToolCallRecorder.UNEXPECTED_FAILURE);
        assertThat(ToolCallRecorder.failure(new RuntimeException("Table \"ORDERS\" not found; SQL statement")))
            .isEqualTo(ToolCallRecorder.UNEXPECTED_FAILURE);
    }

}
