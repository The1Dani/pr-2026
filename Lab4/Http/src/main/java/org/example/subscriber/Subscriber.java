package org.example.subscriber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;

/**
 * Subscriber: connects to a topic's stream and prints each message as it arrives.
 *
 * Usage: Subscriber <broker-address> <topic>
 *   e.g. Subscriber http://192.168.1.10:8080 grades
 *
 * It opens GET /topics/{topic}/stream, which the broker keeps open, and reads it
 * line by line. The stream is Server-Sent Events:
 *
 *   id: 1
 *   event: message
 *   data: {"id":1,"topic":"grades","user":"teacher","content":"...","timestamp":"..."}
 *   (blank line)
 *
 * Only "data:" lines carry a message; ":" comment lines are keep-alives and are skipped.
 * Each message is printed as:  [grades] teacher: Lab 3 grades are online
 *
 * If the connection drops, it reconnects after a short pause.
 */
public class Subscriber {

    private static final Duration RETRY_DELAY = Duration.ofSeconds(2);

    static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("Usage: Subscriber <broker-address> <topic>");
            System.err.println("  e.g. Subscriber http://localhost:8080 grades");
            System.exit(1);
        }
        String broker = normalize(args[0]);
        String topic = args[1];

        URI uri = URI.create(broker + "/topics/" + topic + "/stream");
        // No request timeout: the stream is supposed to stay open forever.
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        HttpRequest request = HttpRequest.newBuilder(uri)
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        ObjectMapper json = new ObjectMapper();

        while (true) {
            try {
                // ofLines() hands us each line as soon as it arrives, without waiting for the end.
                HttpResponse<java.util.stream.Stream<String>> response =
                        http.send(request, HttpResponse.BodyHandlers.ofLines());

                if (response.statusCode() != 200) {
                    System.err.println("Broker answered " + response.statusCode() + "; retrying...");
                } else {
                    System.out.println("Subscribed to [" + topic + "] at " + broker);
                    Iterator<String> lines = response.body().iterator();
                    while (lines.hasNext()) {
                        String line = lines.next();
                        if (line.startsWith("data:")) {
                            JsonNode m = json.readTree(line.substring("data:".length()).trim());
                            System.out.println("[" + m.get("topic").asText() + "] "
                                    + m.get("user").asText() + ": " + m.get("content").asText());
                        }
                        // "id:", "event:", ": keep-alive" and blank lines need no action
                    }
                    System.err.println("Broker closed the stream; reconnecting...");
                }
            } catch (java.io.IOException | java.io.UncheckedIOException e) {
                System.err.println("Lost connection to the broker (" + e.getMessage() + "); retrying...");
            }
            Thread.sleep(RETRY_DELAY);
        }
    }

    /** Accepts "host:8080" or "http://host:8080/" and returns "http://host:8080". */
    static String normalize(String address) {
        String a = address.contains("://") ? address : "http://" + address;
        return a.replaceAll("/+$", "");
    }
}
