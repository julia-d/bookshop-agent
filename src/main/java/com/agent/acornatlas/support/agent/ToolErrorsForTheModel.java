package com.agent.acornatlas.support.agent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.execution.DefaultToolExecutionExceptionProcessor;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor;
import org.springframework.stereotype.Component;

/**
 * What the model reads when a tool fails. Spring AI's default hands it the exception's message,
 * and Hazel may quote that to the customer: a database error or an internal state message has no
 * place in a chat. A {@link ToolRefusal} goes through (written for the model); anything else
 * becomes a fixed line, and the full exception goes to the log.
 * <p>
 * Replaces the autoconfigured processor ({@code ToolCallingAutoConfiguration}, conditional on a
 * missing bean), which the {@code ToolCallingManager} of every {@code ChatClient} tool loop
 * uses. The default still decides what is rethrown (an exception that isn't a
 * {@link RuntimeException} fails the run). {@code spring.ai.tools.throw-exception-on-error}, the
 * only property the replaced bean read, has no effect here: tool errors never fail the run.
 * <p>
 * Covers tools on a {@code ChatClient} (Hazel's). Spring AI Agent's own model graph agents run
 * tools through {@code ToolsContext}, which has its own static default processor; this app gives
 * them no tools.
 */
@Component
class ToolErrorsForTheModel implements ToolExecutionExceptionProcessor {

    static final String UNEXPECTED = "This tool failed unexpectedly. Don't call it again in this message; "
            + "tell the customer you can't look this up right now.";

    private static final Logger log = LoggerFactory.getLogger(ToolErrorsForTheModel.class);

    private final ToolExecutionExceptionProcessor defaults = new DefaultToolExecutionExceptionProcessor(false);

    @Override
    public String process(ToolExecutionException exception) {
        defaults.process(exception);
        return ToolRefusal.in(exception).map(ToolRefusal::getMessage).orElseGet(() -> {
            log.warn("Tool {} failed", exception.getToolDefinition().name(), exception);
            return UNEXPECTED;
        });
    }

}
