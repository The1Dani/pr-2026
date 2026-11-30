package org.example.broker;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The publishers the broker knows, read from a JSON file at startup:
 *
 *   [
 *     {"token": "s3cr3t-teacher", "publisher": "teacher", "topics": ["grades", "news"]},
 *     {"token": "s3cr3t-admin",   "publisher": "admin",   "topics": ["*"]}
 *   ]
 *
 * "*" means every topic.
 */
public class TokenStore {

    /** One known publisher: its name and the topics its token may publish to. */
    public record Publisher(String token, String publisher, Set<String> topics) {
        public boolean mayPublishTo(String topic) {
            return topics.contains("*") || topics.contains(topic);
        }
    }

    private final Map<String, Publisher> byToken = new HashMap<>();

    public TokenStore(Path file) throws IOException {
        List<Publisher> publishers = new ObjectMapper().readValue(file.toFile(), new TypeReference<>() {});
        for (Publisher p : publishers) {
            byToken.put(p.token(), p);
        }
    }

    /** The publisher owning this token, or null for an unknown token. */
    public Publisher find(String token) {
        return token == null ? null : byToken.get(token);
    }

    public int size() {
        return byToken.size();
    }
}
