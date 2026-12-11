package com.agent.acornatlas.support.agent.recording;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.agent.acornatlas.support.escalation.TriageResult;

/**
 * Keeps the triage result of each run until the run's caller reads it, like
 * {@link ToolCallRecorder} does for tool calls.
 */
@Component
public class TriageRecorder {

    private final Map<String, TriageResult> byRun = new ConcurrentHashMap<>();

    public void record(String runId, TriageResult result) {
        byRun.put(runId, result);
    }

    /** The run's triage result, forgetting it; {@code null} for a run that had no triage step. */
    public @Nullable TriageResult drain(String runId) {
        return byRun.remove(runId);
    }

}
