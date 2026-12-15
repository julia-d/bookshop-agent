package com.bookshop.support.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.UncheckedIOException;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * What the model reads when a tool fails: refusals as written, everything else as a fixed line.
 */
class ToolErrorsForTheModelTest {

    private static final ToolDefinition TRACK = ToolDefinition.builder()
        .name("trackShipment")
        .description("Track a shipment")
        .inputSchema("{}")
        .build();

    private final ToolErrorsForTheModel processor = new ToolErrorsForTheModel();

    @Test
    void aRefusalReachesTheModelAsWritten() {
        ToolRefusal refusal = new ToolRefusal(SupportAssistantTools.MISSING_ORDER_ID);
        assertThat(processor.process(new ToolExecutionException(TRACK, refusal)))
            .isEqualTo(SupportAssistantTools.MISSING_ORDER_ID);
    }

    @Test
    void anyOtherErrorBecomesTheFixedLine() {
        String sql = "Table \"ORDERS\" not found; SQL statement: SELECT * FROM orders WHERE customer_id = ?";

        assertThat(processor.process(new ToolExecutionException(TRACK, new DataAccessResourceFailureException(sql))))
            .isEqualTo(ToolErrorsForTheModel.UNEXPECTED)
            .doesNotContain("ORDERS", "SQL");
        assertThat(processor.process(new ToolExecutionException(TRACK,
                new IllegalStateException("No agent run in the tool context"))))
            .isEqualTo(ToolErrorsForTheModel.UNEXPECTED);
        assertThat(processor.process(new ToolExecutionException(TRACK, new IllegalArgumentException("bad input"))))
            .as("only a ToolRefusal is written for the model")
            .isEqualTo(ToolErrorsForTheModel.UNEXPECTED);
    }

    @Test
    void anErrorThatIsNoRuntimeExceptionStillFailsTheRun() {
        ToolExecutionException checked = new ToolExecutionException(TRACK, new java.io.IOException("disk"));

        assertThatExceptionOfType(ToolExecutionException.class).isThrownBy(() -> processor.process(checked));
        assertThat(processor.process(new ToolExecutionException(TRACK,
                new UncheckedIOException(new java.io.IOException("disk")))))
            .isEqualTo(ToolErrorsForTheModel.UNEXPECTED);
    }

}
