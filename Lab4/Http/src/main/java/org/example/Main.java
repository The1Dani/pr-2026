package org.example;

import org.example.broker.BrokerServer;

import java.nio.file.Path;

/** Usage: Main [port=8080] [data-dir=data] [tokens-file=tokens.json] */
public class Main {
    static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        Path dataDir = Path.of(args.length > 1 ? args[1] : "data");
        Path tokens = Path.of(args.length > 2 ? args[2] : "tokens.json");
        new BrokerServer(port, dataDir, tokens).start();
    }
}
