package org.example.broker;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * One topic: a FIFO queue of messages waiting to be delivered, plus the clients
 * currently subscribed to it.
 *
 * Publishing only puts a message at the tail of the queue. Delivery is done separately
 * by this topic's {@link Dispatcher}, which takes messages from the head in order.
 *
 * All coordination uses this object's monitor (synchronized + wait/notifyAll):
 * the dispatcher sleeps in {@link #awaitNext()} until there is both a message and
 * someone to deliver it to.
 */
public class Topic {

    /** What the dispatcher gets: the next message and who it should go to. */
    public record Delivery(Message message, List<BlockingQueue<Message>> subscribers) {
    }

    private final String name;
    private final TopicStore store;
    private final Deque<Message> queue = new ArrayDeque<>();
    private final Set<BlockingQueue<Message>> subscribers = new CopyOnWriteArraySet<>();
    private long nextId;

    /** A brand-new, empty topic. */
    public Topic(String name, TopicStore store) {
        this(name, store, new TopicStore.Snapshot(1, List.of()));
    }

    /** A topic restored from disk: its undelivered messages and the next id to hand out. */
    public Topic(String name, TopicStore store, TopicStore.Snapshot saved) {
        this.name = name;
        this.store = store;
        this.nextId = saved.nextId();
        this.queue.addAll(saved.pending());
    }

    /**
     * Stamps the content with the next id and the current time and appends it to the queue.
     * The topic is saved to disk before this returns, so an accepted message survives a restart.
     */
    public synchronized Message publish(String user, String content) {
        Message message = new Message(nextId++, name, user, content, Instant.now().toString());
        queue.addLast(message);
        try {
            persist();
        } catch (RuntimeException e) {
            queue.removeLast(); // not on disk -> not accepted
            nextId--;
            throw e;
        }
        notifyAll(); // wake the dispatcher: there is work
        return message;
    }

    /** Writes the current state to disk. Called with the monitor held. */
    private void persist() {
        store.save(name, new TopicStore.Snapshot(nextId, List.copyOf(queue)));
    }

    /**
     * Blocks until the queue has a message AND at least one subscriber is connected,
     * then removes the oldest message and returns it with the current subscribers.
     *
     * While nobody is subscribed, messages stay queued instead of being thrown away.
     */
    public synchronized Delivery awaitNext() throws InterruptedException {
        while (queue.isEmpty() || subscribers.isEmpty()) {
            wait();
        }
        Message next = queue.pollFirst();
        persist(); // the message leaves the queue, so it leaves the file too
        return new Delivery(next, List.copyOf(subscribers));
    }

    /** Registers a new subscriber and returns the inbox the dispatcher will fill. */
    public synchronized BlockingQueue<Message> subscribe() {
        BlockingQueue<Message> inbox = new LinkedBlockingQueue<>();
        subscribers.add(inbox);
        notifyAll(); // wake the dispatcher: queued messages can now be delivered
        return inbox;
    }

    public synchronized void unsubscribe(BlockingQueue<Message> inbox) {
        subscribers.remove(inbox);
    }

    public String name() {
        return name;
    }

    /** Messages still waiting to be delivered. */
    public synchronized int size() {
        return queue.size();
    }

    public int subscriberCount() {
        return subscribers.size();
    }
}
