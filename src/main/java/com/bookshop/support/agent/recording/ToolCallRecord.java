package com.bookshop.support.agent.recording;

/**
 * One tool call the support assistant made during a run, for the behind-the-scenes panel.
 */
public record ToolCallRecord(String name, String arguments, String result) {
}
