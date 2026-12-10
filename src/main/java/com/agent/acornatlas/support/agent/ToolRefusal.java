package com.agent.acornatlas.support.agent;

/**
 * A tool's answer to a call it can't serve, written for the model: what was wrong and what to
 * do instead, with no internal details. The only tool error text the Behind-the-scenes panel
 * shows; any other exception appears there as a generic line (the log has the full one).
 */
class ToolRefusal extends IllegalArgumentException {

    ToolRefusal(String message) {
        super(message);
    }

}
