package com.agent.acornatlas.support.agent.desk;

/**
 * The run finished without any text for the customer.
 */
class EmptyAnswerException extends IllegalStateException {

    EmptyAnswerException() {
        super("Hazel's answer had no text");
    }

}
