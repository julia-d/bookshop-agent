package com.agent.acornatlas.support.agent.recording;

/**
 * One tool call Hazel made during a run, for the behind-the-scenes panel.
 */
public record ToolCallRecord(String name, String arguments, String result) {
}
