package org.example.broker;

import java.util.concurrent.BlockingQueue;

/**
 * Background task that delivers one topic's messages.
 *
 * Loop forever:
 *   1. wait for the next message (and for at least one subscriber)
 *   2. take it out of the topic's queue, oldest first
 *   3. hand a copy to every subscriber of the topic
 *
 * There is exactly one dispatcher per topic, so messages of a topic are delivered
 * strictly in order, and a busy topic never delays another topic.
 *
 * It delivers into each subscriber's inbox rather than writing to the network itself.
 * Each subscriber's own connection thread writes its inbox to the socket. That way a
 * slow or stuck client cannot block delivery to everyone else.
 */
public class Dispatcher implements Runnable {

    private final Topic topic;

    public Dispatcher(Topic topic) {
        this.topic = topic;
    }

    @Override
    public void run() {
        System.out.println("Dispatcher started for '" + topic.name() + "'");
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Topic.Delivery delivery = topic.awaitNext();

                for (BlockingQueue<Message> inbox : delivery.subscribers()) {
                    inbox.offer(delivery.message()); // unbounded queue: never blocks
                }

                System.out.println("Delivered " + delivery.message()
                        + " to " + delivery.subscribers().size() + " subscriber(s)");
            }
        } catch (InterruptedException e) {
            // broker is shutting down
        }
        System.out.println("Dispatcher stopped for '" + topic.name() + "'");
    }
}
