package com.creneaulibre.backend.notification;

/**
 * Answer of a provider, or the lack of one.
 *
 * @param state whether the provider answered, and otherwise whether it can have received the message
 * @param status HTTP status; 0 without any answer
 * @param code "code" field of the JSON body of a refusal (Twilio); 0 without any
 * @param name "name" field of the JSON body of a refusal (Resend), or its "type"; empty without any. Never to be logged
 *     nor stored as is
 * @param retryAfter Retry-After header; null without any
 * @param messageId sanitized provider message identifier (e.g. Twilio MessageSid); null without any
 */
record HttpReply(State state, int status, int code, String name, String retryAfter, String messageId) {

    enum State {
        ANSWERED,
        /** No connection: the provider cannot have received anything. */
        NOT_CONNECTED,
        /** The request may have left, and been processed. */
        NO_ANSWER
    }

    static HttpReply answered(int status, int code, String name, String retryAfter) {
        return answered(status, code, name, retryAfter, null);
    }

    static HttpReply answered(int status, int code, String name, String retryAfter, String messageId) {
        return new HttpReply(State.ANSWERED, status, code, name, retryAfter, messageId);
    }

    static HttpReply withoutAnswer(boolean connected) {
        return new HttpReply(connected ? State.NO_ANSWER : State.NOT_CONNECTED, 0, 0, "", null, null);
    }
}
