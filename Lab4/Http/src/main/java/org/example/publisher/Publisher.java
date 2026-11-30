package org.example.publisher;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * Publisher: reads lines typed by the user and publishes each one to a topic.
 *
 * Usage: Publisher <broker-address> <topic> <token>
 *   e.g. Publisher http://192.168.1.10:8080 grades s3cr3t-teacher
 *
 * For every line: POST /topics/{topic}/messages with "Authorization: Bearer <token>"
 * and {"content": line}. The broker answers 202 Accepted and the stored message (with its id).
 * The publisher's name comes from the token. A 401 (unknown token) or 403 (topic not
 * allowed for this token) ends the program, since every next message would fail the same way.
 * Typing an empty line does nothing; Ctrl+D (end of input) quits.
 */
public class Publisher {

    static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("Usage: Publisher <broker-address> <topic> <token>");
            System.err.println("  e.g. Publisher http://localhost:8080 grades s3cr3t-teacher");
            System.exit(1);
        }
        String broker = normalize(args[0]);
        String topic = args[1];
        String token = args[2];

        URI uri = URI.create(broker + "/topics/" + topic + "/messages");
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        ObjectMapper json = new ObjectMapper();

        System.out.println("Publishing to [" + topic + "] at " + broker
                + ". Type a message and press Enter (Ctrl+D to quit).");

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            if (line.isBlank()) continue;

            String body = json.writeValueAsString(Map.of("content", line));
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 202) {
                    long id = json.readTree(response.body()).get("id").asLong();
                    System.out.println("  sent as #" + id);
                } else if (response.statusCode() == 401 || response.statusCode() == 403) {
                    System.err.println("  broker answered " + response.statusCode() + ": " + response.body());
                    System.exit(2);
                } else {
                    System.err.println("  broker answered " + response.statusCode() + ": " + response.body());
                }
            } catch (java.io.IOException e) {
                System.err.println("  could not reach the broker: " + e.getMessage());
            }
        }
    }

    /** Accepts "host:8080" or "http://host:8080/" and returns "http://host:8080". */
    static String normalize(String address) {
        String a = address.contains("://") ? address : "http://" + address;
        return a.replaceAll("/+$", "");
    }
}
