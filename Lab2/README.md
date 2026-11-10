# Coffee Client

A Java console client for the [CoffeeServer](CoffeeServer/README.md). The same
program runs in one of two roles:

- **client**: shows the menu and places orders.
- **provider**: delivers stock and answers restock requests from the server automatically.

## Build and run

You need Java 27 and Maven. Start the server first (`cd CoffeeServer && dotnet run`).

```bash
mvn compile
java -cp target/classes org.example.Main <host> <port> [client|provider]

# examples
java -cp target/classes org.example.Main 127.0.0.1 4000            # client (default)
java -cp target/classes org.example.Main 127.0.0.1 4000 provider
```

## Commands

| Role | Command | Sent to the server |
|---|---|---|
| client | `menu` | `{"action":"menu"}` |
| client | `order coffee=1 tea=2` | `{"action":"order","coffee":1,"tea":2}` |
| provider | `deliver coffee=20` | `{"action":"delivery","coffee":20}` |
| both | `{...}` | the raw JSON line, unchanged (for testing) |
| both | `help` / `quit` | shows the help / disconnects |

Invalid input is reported locally and not sent. This includes unknown commands,
items not written as `product=qty`, products given twice, and commands the role
cannot use.

## Example

```
$ java -cp target/classes org.example.Main 127.0.0.1 4000
Connected to /127.0.0.1:4000 from /127.0.0.1:51234 as client
> menu
[server] {"Coffee":31,"Tea":24,"Croissant":13}
> order coffee=1 croissant=2
[server] {"TimeToReady":8}
[server] {"Message":"Your order is ready!"}
> quit
Bye.
```

## How it works

1. **Connect:** opens a TCP socket (5-second timeout).
2. **Handshake:** the first message is `{"role":"client"}` or `{"role":"provider"}`.
3. **Two threads:** the main thread reads the keyboard and sends commands. A
   background thread prints server messages as soon as they arrive, including
   ones nobody asked for, like "order ready" and restock requests.
4. **Framing:** every message is one JSON line ending in `\r\n`, as the server
   requires. `readLine()` copes with TCP splitting or joining messages.
5. **Provider auto-restock:** a restock request such as `{"Coffee":27}` is
   answered right away with `{"action":"delivery","coffee":27}`.
6. **Exit:** typing `quit` or pressing Ctrl+D, or the server closing the
   connection, ends the program cleanly.

## Source files (`src/main/java/org/example/`)

| File | Purpose |
|---|---|
| `Main.java` | Entry point: reads the arguments, connects, sends the handshake, runs the keyboard loop |
| `Connection.java` | TCP socket; `send()` is synchronized so the two threads never mix messages |
| `CommandParser.java` | Turns typed commands into JSON and checks them against the role |
| `MessageReader.java` | Background thread that receives and prints server messages |
| `Provider.java` | Answers restock requests automatically (provider role only) |
| `Console.java` | Thread-safe output that keeps the `> ` prompt intact |
| `Json.java` | Small hand-written JSON builder and regex reader for flat objects |
