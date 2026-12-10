package com.agent.acornatlas.support.agent;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.stereotype.Component;

/**
 * Records the tool calls of each run, keyed by run id. Installed on the top-level agent, so
 * it also sees the tool calls of the Hazel subagent. A call refused by a tool call limit
 * never reaches the tool, so it isn't recorded. Failed calls show only a {@link ToolRefusal}
 * message: the records reach the customer page's Behind-the-scenes panel.
 */
@Component
public class ToolCallRecorder implements ToolCallInterceptor {

    private final Map<String, List<ToolCallRecord>> callsByRun = new ConcurrentHashMap<>();

    @Override
    public String aroundToolCall(Joinpoint jp, String name, String arguments, ExecutionContext context) {
        List<ToolCallRecord> calls = callsByRun.computeIfAbsent(context.getRunId().runId(),
                runId -> new CopyOnWriteArrayList<>());
        try {
            String result = jp.proceed(name, arguments, context);
            calls.add(new ToolCallRecord(name, arguments, result));
            return result;
        }
        catch (RuntimeException ex) {
            calls.add(new ToolCallRecord(name, arguments, failure(ex)));
            throw ex;
        }
    }

    static final String UNEXPECTED_FAILURE = "failed: the tool failed unexpectedly (details in the server log)";

    /**
     * What the panel shows for a failed call: a {@link ToolRefusal} message (written for the
     * model, no internals), anything else as a fixed line. Tool callbacks wrap the exception, so
     * the cause chain is searched.
     */
    static String failure(Throwable ex) {
        Throwable cause = ex;
        for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.getCause()) {
            if (cause instanceof ToolRefusal refusal) {
                return "failed: " + refusal.getMessage();
            }
        }
        return UNEXPECTED_FAILURE;
    }

    /**
     * The tool calls of the run, in order, forgetting them.
     */
    public List<ToolCallRecord> drain(String runId) {
        List<ToolCallRecord> calls = callsByRun.remove(runId);
        return calls == null ? List.of() : List.copyOf(calls);
    }

}
