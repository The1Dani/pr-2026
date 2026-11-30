package org.example;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One protocol datagram, serialized as a flat JSON object, e.g.
 * <pre>{"type":"MSG","sessionId":"...","username":"alice","text":"hello"}</pre>
 * Fields that don't apply to a type are null and left out of the JSON.
 */
public record Packet(String type, String sessionId, String username, String to, String text) {

    public static final String HEARTBEAT = "HEARTBEAT";
    public static final String BYE = "BYE";
    public static final String MSG = "MSG";
    public static final String DIRECT = "DIRECT";
    public static final String HELLO = "HELLO";

    /** HEARTBEAT: only identifies the sender. */
    public static Packet heartbeat(String sessionId, String username) {
        return new Packet(HEARTBEAT, sessionId, username, null, null);
    }

    /** BYE: the sender is leaving now. */
    public static Packet bye(String sessionId, String username) {
        return new Packet(BYE, sessionId, username, null, null);
    }

    /** HELLO: broadcast once on startup to announce that the sender joined the channel. */
    public static Packet hello(String sessionId, String username) {
        return new Packet(HELLO, sessionId, username, null, null);
    }

    /** Public chat message for everyone. */
    public static Packet broadcast(String sessionId, String username, String text) {
        return new Packet(MSG, sessionId, username, null, text);
    }

    /** Private message for the client whose session id is {@code toSessionId}. */
    public static Packet direct(String sessionId, String username, String toSessionId, String text) {
        return new Packet(DIRECT, sessionId, username, toSessionId, text);
    }

    // ---------------------------------------------------------------- writing

    public String toJson() {
        StringBuilder sb = new StringBuilder("{");
        appendField(sb, "type", type);
        appendField(sb, "sessionId", sessionId);
        appendField(sb, "username", username);
        appendField(sb, "to", to);
        appendField(sb, "text", text);
        return sb.append('}').toString();
    }

    private static void appendField(StringBuilder sb, String name, String value) {
        if (value == null) {
            return;
        }
        if (sb.length() > 1) {
            sb.append(',');
        }
        sb.append('"').append(name).append("\":");
        writeString(sb, value);
    }

    private static void writeString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    // ---------------------------------------------------------------- reading

    /**
     * Parses a flat JSON object into a packet.
     *
     * @throws IllegalArgumentException if the text is not valid JSON of the expected shape
     */
    public static Packet fromJson(String json) {
        Map<String, Object> fields = new Parser(json).parseObject();
        return new Packet(
                asString(fields.get("type")),
                asString(fields.get("sessionId")),
                asString(fields.get("username")),
                asString(fields.get("to")),
                asString(fields.get("text")));
    }

    private static String asString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String s) {
            return s;
        }
        throw new IllegalArgumentException("Expected a string, got: " + value);
    }

    /** Minimal JSON reader for one flat object with string, number, boolean or null values. */
    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) {
            this.s = s;
        }

        Map<String, Object> parseObject() {
            Map<String, Object> result = new LinkedHashMap<>();
            skipWhitespace();
            expect('{');
            skipWhitespace();
            if (peek() == '}') {
                pos++;
            } else {
                while (true) {
                    skipWhitespace();
                    String key = readString();
                    skipWhitespace();
                    expect(':');
                    skipWhitespace();
                    result.put(key, readValue());
                    skipWhitespace();
                    char c = next();
                    if (c == '}') {
                        break;
                    }
                    if (c != ',') {
                        throw error("Expected ',' or '}'");
                    }
                }
            }
            skipWhitespace();
            if (pos != s.length()) {
                throw error("Unexpected trailing characters");
            }
            return result;
        }

        private Object readValue() {
            char c = peek();
            if (c == '"') {
                return readString();
            }
            if (c == '-' || Character.isDigit(c)) {
                return readNumber();
            }
            if (s.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            if (s.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            throw error("Unsupported value");
        }

        private Number readNumber() {
            int start = pos;
            while (pos < s.length() && "+-0123456789.eE".indexOf(s.charAt(pos)) >= 0) {
                pos++;
            }
            String num = s.substring(start, pos);
            try {
                return num.matches("-?\\d+") ? (Number) Long.parseLong(num) : (Number) Double.parseDouble(num);
            } catch (NumberFormatException e) {
                throw error("Invalid number '" + num + "'");
            }
        }

        private String readString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = next();
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                char e = next();
                switch (e) {
                    case '"', '\\', '/' -> sb.append(e);
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        if (pos + 4 > s.length()) {
                            throw error("Bad unicode escape");
                        }
                        try {
                            sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                        } catch (NumberFormatException ex) {
                            throw error("Bad unicode escape");
                        }
                        pos += 4;
                    }
                    default -> throw error("Bad escape '\\" + e + "'");
                }
            }
        }

        private void skipWhitespace() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }

        private char peek() {
            if (pos >= s.length()) {
                throw error("Unexpected end of input");
            }
            return s.charAt(pos);
        }

        private char next() {
            char c = peek();
            pos++;
            return c;
        }

        private void expect(char c) {
            if (next() != c) {
                throw error("Expected '" + c + "'");
            }
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at position " + pos);
        }
    }
}
