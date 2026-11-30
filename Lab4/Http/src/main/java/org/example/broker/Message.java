package org.example.broker;

/**
 * One message stored in the broker.
 *
 * @param id        position inside its topic: 1, 2, 3... (defines the order)
 * @param topic     the topic it was published to
 * @param user      name of the user who published it
 * @param content   the payload the client sent
 * @param timestamp when the broker received it (ISO-8601, UTC)
 */
public record Message(long id, String topic, String user, String content, String timestamp) {
}
