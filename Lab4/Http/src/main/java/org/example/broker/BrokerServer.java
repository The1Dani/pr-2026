package org.example.broker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * HTTP front door of the broker.
 *
 * Endpoints:
 *   POST /topics/{topic}/messages   body {"user": "...", "content": "..."}
 *                                                           -> 202 + the stored message
 *   GET  /topics                                            -> 200 + every topic with its size
 *   GET  /topics/{topic}/stream                             -> 200 + a never-ending Server-Sent Events
 *                                                              stream of new messages as they arrive
 *
 * Topics are created automatically the first time anyone publishes to or streams them.
 * Each topic gets its own background {@link Dispatcher} that takes messages out of the
 * topic's queue in order and delivers them to the topic's subscribers.
 */
public class BrokerServer {

    private static final Pattern TOPIC_NAME = Pattern.compile("[A-Za-z0-9._-]{1,100}");
    private static final long KEEP_ALIVE_SECONDS = 15;

    private final HttpServer server;
    private final ConcurrentMap<String, Topic> topics = new ConcurrentHashMap<>();
    private final List<Thread> dispatchers = new CopyOnWriteArrayList<>();
    private final ObjectMapper json = new ObjectMapper();

    public BrokerServer(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        // One virtual thread per request. Streams block for a long time, and virtual
        // threads make that cheap, so many open streams don't starve other requests.
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/topics", this::handle);
    }

    public void start() {
        server.start();
        System.out.println("Broker listening on http://localhost:" + server.getAddress().getPort());
    }

    public void stop() {
        server.stop(0);
        dispatchers.forEach(Thread::interrupt);
    }

    // ---------------------------------------------------------------- routing

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod();
            // "/topics/orders/messages" -> ["topics", "orders", "messages"]
            String[] parts = exchange.getRequestURI().getPath().replaceAll("^/+|/+$", "").split("/+");

            if (parts.length == 1) {                                   // /topics
                if (method.equals("GET")) listTopics(exchange);
                else methodNotAllowed(exchange, "GET");
                return;
            }

            if (parts.length == 3) {                                   // /topics/{topic}/...
                String topic = parts[1];
                if (!TOPIC_NAME.matcher(topic).matches()) {
                    send(exchange, 400, Map.of("error", "Topic name must match " + TOPIC_NAME.pattern()));
                    return;
                }
                switch (parts[2]) {
                    case "messages" -> {
                        if (method.equals("POST")) publish(exchange, topic);
                        else methodNotAllowed(exchange, "POST");
                    }
                    case "stream" -> {
                        if (method.equals("GET")) stream(exchange, topic);
                        else methodNotAllowed(exchange, "GET");
                    }
                    default -> notFound(exchange);
                }
                return;
            }

            notFound(exchange);
        } catch (Exception e) {
            // If the response already started (e.g. a stream) we can't send a status any more.
            if (exchange.getResponseCode() == -1) {
                send(exchange, 500, Map.of("error", String.valueOf(e.getMessage())));
            }
        }
    }

    /** Finds a topic, or creates it and starts its background dispatcher. */
    private Topic topic(String name) {
        return topics.computeIfAbsent(name, n -> {
            Topic topic = new Topic(n);
            dispatchers.add(Thread.ofVirtual().name("dispatcher-" + n).start(new Dispatcher(topic)));
            return topic;
        });
    }

    // ---------------------------------------------------------------- handlers

    /** POST /topics/{topic}/messages */
    private void publish(HttpExchange exchange, String topicName) throws IOException {
        JsonNode node;
        try {
            node = json.readTree(exchange.getRequestBody().readAllBytes());
        } catch (IOException e) {
            send(exchange, 400, Map.of("error", "Body must be valid JSON"));
            return;
        }
        if (node == null || !node.hasNonNull("content")) {
            send(exchange, 400, Map.of("error", "Missing field 'content'"));
            return;
        }

        JsonNode content = node.get("content");
        String text = content.isTextual() ? content.asText() : content.toString();
        String user = node.hasNonNull("user") ? node.get("user").asText() : "anonymous";

        Message stored = topic(topicName).publish(user, text);
        System.out.println("Queued   " + stored);
        // 202 Accepted: the message is queued; the topic's dispatcher delivers it later.
        send(exchange, 202, stored);
    }

    /** GET /topics */
    private void listTopics(HttpExchange exchange) throws IOException {
        List<Map<String, Object>> result = topics.values().stream()
                .sorted(Comparator.comparing(Topic::name))
                .map(t -> Map.<String, Object>of(
                        "topic", t.name(),
                        "size", t.size(),
                        "subscribers", t.subscriberCount()))
                .toList();
        send(exchange, 200, result);
    }

    /**
     * GET /topics/{topic}/stream
     *
     * Keeps the connection open and pushes each new message as a Server-Sent Event:
     *
     *   id: 3
     *   event: message
     *   data: {"id":3,"topic":"orders","content":"...","timestamp":"..."}
     *   (blank line)
     *
     * If nothing arrives for a while, it writes a comment line (": keep-alive"). That keeps
     * proxies from closing the connection, and it is how we notice a client has gone: writing
     * to a closed socket throws IOException.
     */
    private void stream(HttpExchange exchange, String topicName) throws IOException {
        Topic topic = topic(topicName);
        BlockingQueue<Message> inbox = topic.subscribe();
        System.out.println("Stream opened on '" + topicName + "' (" + topic.subscriberCount() + " subscriber(s))");

        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, 0); // length 0 = chunked: body of unknown length

        try (OutputStream out = exchange.getResponseBody()) {
            write(out, ": subscribed to " + topicName + "\n\n");
            while (true) {
                Message message = inbox.poll(KEEP_ALIVE_SECONDS, TimeUnit.SECONDS);
                if (message == null) {
                    write(out, ": keep-alive\n\n");
                } else {
                    write(out, "id: " + message.id() + "\n"
                            + "event: message\n"
                            + "data: " + json.writeValueAsString(message) + "\n\n");
                }
            }
        } catch (IOException | InterruptedException e) {
            // Client disconnected (or server stopping): just clean up.
        } finally {
            topic.unsubscribe(inbox);
            System.out.println("Stream closed on '" + topicName + "' (" + topic.subscriberCount() + " subscriber(s))");
        }
    }

    // ---------------------------------------------------------------- helpers

    private static void write(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush(); // push the chunk to the client now instead of buffering it
    }

    private void notFound(HttpExchange exchange) throws IOException {
        send(exchange, 404, Map.of("error", "No route for " + exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath()));
    }

    private void methodNotAllowed(HttpExchange exchange, String allowed) throws IOException {
        exchange.getResponseHeaders().set("Allow", allowed);
        send(exchange, 405, Map.of("error", "Use " + allowed + " on this path"));
    }

    private void send(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] bytes = json.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
