package org.example;

import java.util.List;
import java.util.Scanner;
import java.util.UUID;

public class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 2) {
            System.err.println("Usage: java org.example.Main [subnet, e.g. 192.168.1.0/24] [passphrase]");
            System.exit(1);
        }
        Subnet subnet;
        try {
            subnet = new Subnet(args.length >= 1 ? args[0] : Config.DEFAULT_SUBNET);
        } catch (Exception e) {
            System.err.println("Invalid subnet: " + e.getMessage());
            System.exit(1);
            return;
        }
        // Passphrase for private messages: from the second argument, otherwise asked after the username.
        String passphraseArg = args.length == 2 ? args[1] : null;
        if (passphraseArg != null && passphraseArg.isEmpty()) {
            System.err.println("Passphrase cannot be empty.");
            System.exit(1);
        }

        Scanner in = new Scanner(System.in);
        String username = askUsername(in);
        MessageCipher cipher = new MessageCipher(passphraseArg != null ? passphraseArg : askPassphrase(in));
        String sessionId = UUID.randomUUID().toString();

        PeerRegistry registry = new PeerRegistry();
        try (UdpChannel channel = new UdpChannel(Config.PORT, Config.BROADCAST_ADDRESS)) {
            ChatService chat = new ChatService(channel, registry, sessionId, username, cipher);
            // Closed in reverse order: heartbeat (sends BYE) before listener, both before the channel.
            try (PresenceListener listener = new PresenceListener(channel, chat, sessionId, registry, subnet, cipher);
                 HeartbeatService heartbeat = new HeartbeatService(channel, sessionId, username)) {
                listener.start();
                // On Ctrl+C the try block never finishes, so send BYE from a shutdown hook as well.
                Runtime.getRuntime().addShutdownHook(new Thread(heartbeat::close, "bye-on-exit"));
                System.out.println("Joined as '" + username + "' on subnet " + subnet
                        + " (broadcast " + channel.broadcastAddress().getHostAddress() + ":" + Config.PORT
                        + ", private messages on port " + channel.unicastPort() + "). Heartbeat every "
                        + Config.HEARTBEAT_INTERVAL_SECONDS + " s, timeout after "
                        + Config.MISSED_HEARTBEATS_LIMIT + " missed heartbeats.");
                printHelp();
                // Announce that we joined; heartbeats then keep us marked as online.
                chat.announce();
                heartbeat.start();

                while (in.hasNextLine()) {
                    String line = in.nextLine().trim();
                    if (line.isEmpty()) {
                        continue;
                    }
                    if (line.equals("/quit")) {
                        break;
                    }
                    try {
                        handleCommand(line, chat, registry);
                    } catch (Exception e) {
                        System.err.println("Send failed: " + e.getMessage());
                    }
                }
            }
        }
    }

    private static void handleCommand(String line, ChatService chat, PeerRegistry registry) throws Exception {
        if (line.equals("/help")) {
            printHelp();
        } else if (line.equals("/users")) {
            List<Peer> peers = registry.activePeers();
            if (peers.isEmpty()) {
                System.out.println("* No other users online.");
            } else {
                System.out.println("* Online: " + peers);
            }
        } else if (line.startsWith("/sendto")) {
            // /sendto <username> <message>
            String[] parts = line.split("\\s+", 3);
            if (parts.length < 3 || !parts[0].equals("/sendto")) {
                System.out.println("Usage: /sendto <username> <message>");
                return;
            }
            String message = parts[2];
            if (!checkLength(message)) {
                return;
            }
            ChatService.SendResult result = chat.sendTo(parts[1], message);
            if (result.online() == 0) {
                System.out.println("* User '" + parts[1] + "' is not online. Use /users to see who is.");
            } else if (result.delivered() == 0) {
                System.out.println("* Don't know " + parts[1] + "'s private port yet (their HELLO was lost)."
                        + " Asked again, try in a few seconds.");
            } else {
                System.out.println("[private to " + parts[1] + "] " + message);
            }
        } else if (line.startsWith("/")) {
            System.out.println("Unknown command. Type /help.");
        } else if (checkLength(line)) {
            chat.broadcast(line);
        }
    }

    private static boolean checkLength(String message) {
        if (message.length() > Config.MAX_MESSAGE_LENGTH) {
            System.out.println("Message must be at most " + Config.MAX_MESSAGE_LENGTH + " characters.");
            return false;
        }
        return true;
    }

    private static void printHelp() {
        System.out.println("Commands:");
        System.out.println("  <text>                      broadcast a message to everyone");
        System.out.println("  /sendto <username> <text>   send an encrypted private message to one user");
        System.out.println("  /users                      list online users");
        System.out.println("  /help                       show this help");
        System.out.println("  /quit                       leave");
    }

    /** Shared secret for private messages; everyone you want to message privately must use the same one. */
    private static String askPassphrase(Scanner in) {
        while (true) {
            System.out.print("Enter passphrase for private messages: ");
            if (!in.hasNextLine()) {
                System.exit(0);
            }
            String passphrase = in.nextLine();
            if (passphrase.isEmpty()) {
                System.out.println("Passphrase cannot be empty.");
            } else {
                return passphrase;
            }
        }
    }

    private static String askUsername(Scanner in) {
        while (true) {
            System.out.print("Enter username: ");
            if (!in.hasNextLine()) {
                System.exit(0);
            }
            String name = in.nextLine().trim();
            if (name.isEmpty()) {
                System.out.println("Username cannot be empty.");
            } else if (name.length() > Config.MAX_USERNAME_LENGTH) {
                System.out.println("Username must be at most " + Config.MAX_USERNAME_LENGTH + " characters.");
            } else {
                return name;
            }
        }
    }
}
