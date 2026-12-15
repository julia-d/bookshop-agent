package com.bookshop.support.agent.desk;

/**
 * The run finished without any text for the customer.
 */
class EmptyAnswerException extends IllegalStateException {

    EmptyAnswerException() {
        super("The support assistant's answer had no text");
    }

}
