package org.example.broker;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps every topic on disk, one JSON file per topic:
 *
 *   data/topics/grades.json   {"nextId": 8, "pending": [ {...message 6...}, {...message 7...} ]}
 *
 * "pending" are the messages not delivered yet, "nextId" is the id the next message gets,
 * so after a restart nothing is lost and the ids go on.
 *
 * A file is never overwritten in place. The new content goes to "grades.json.tmp", is forced
 * to the disk, and only then renamed over "grades.json". A rename is atomic, so if the broker
 * is killed in the middle, the file is either the old version or the new one, never half of it.
 */
public class TopicStore {

    /** What is saved for one topic. */
    public record Snapshot(long nextId, List<Message> pending) {
    }

    /** A topic read back from disk. */
    public record Loaded(String name, Snapshot snapshot) {
    }

    private static final String SUFFIX = ".json";
    private static final String TMP_SUFFIX = ".json.tmp";

    private final Path dir;
    private final ObjectMapper json = new ObjectMapper();

    public TopicStore(Path dataDir) throws IOException {
        this.dir = dataDir.resolve("topics");
        Files.createDirectories(dir);
    }

    /** Atomically replaces the topic's file with the given state. */
    public void save(String topic, Snapshot snapshot) {
        Path target = dir.resolve(topic + SUFFIX);
        Path tmp = dir.resolve(topic + TMP_SUFFIX);
        try {
            byte[] bytes = json.writeValueAsBytes(snapshot);
            try (FileChannel channel = FileChannel.open(tmp,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true); // make sure the bytes are really on the disk before the rename
            }
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save topic '" + topic + "'", e);
        }
    }

    /** Reads every saved topic. Leftover temporary files (from a crash mid-write) are deleted. */
    public List<Loaded> loadAll() throws IOException {
        List<Loaded> result = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path file : files) {
                String fileName = file.getFileName().toString();
                if (fileName.endsWith(TMP_SUFFIX)) {
                    Files.deleteIfExists(file);
                } else if (fileName.endsWith(SUFFIX)) {
                    String topic = fileName.substring(0, fileName.length() - SUFFIX.length());
                    result.add(new Loaded(topic, json.readValue(file.toFile(), Snapshot.class)));
                }
            }
        }
        return result;
    }
}
