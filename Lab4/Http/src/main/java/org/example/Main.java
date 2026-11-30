package org.example;

import org.example.broker.BrokerServer;

public class Main {
    static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        new BrokerServer(port).start();
    }
}
