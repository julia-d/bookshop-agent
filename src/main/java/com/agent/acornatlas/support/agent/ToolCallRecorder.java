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
 * never reaches the tool, so it isn't recorded.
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
            calls.add(new ToolCallRecord(name, arguments, "failed: " + ex.getMessage()));
            throw ex;
        }
    }

    /**
     * The tool calls of the run, in order, forgetting them.
     */
    public List<ToolCallRecord> drain(String runId) {
        List<ToolCallRecord> calls = callsByRun.remove(runId);
        return calls == null ? List.of() : List.copyOf(calls);
    }

}
