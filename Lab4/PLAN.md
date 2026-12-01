# Lab 4 – Part 2 (gRPC) plan

Scope: Part 2 only (Tasks 1–3 → grade 8/9/10). Broker = C# in `grpc/`; publisher + subscriber = Python (async, `grpc.aio`) in separate folders inside `grpc/`.

## Layout
```
grpc/
  grpc.csproj            Sdk=Microsoft.NET.Sdk.Web, Grpc.AspNetCore, <Protobuf GrpcServices="Server">
  Program.cs             Kestrel HTTP/2 only (h2c, port 5000), DI, MapGrpcService — no HTTP API
  Protos/broker.proto    the one shared contract
  Broker/
    BrokerService.cs     Publish / Subscribe / ListTopics (thin: validate → auth → store → queue)
    MessageStore.cs      topics, ids, persistence (Task 2)
    Subscribers.cs       topic → {subscriberId → Channel<Message>}
    DeliveryWorker.cs    BackgroundService: queue consumer, fan-out
    TokenStore.cs        tokens.json (Task 3)
    Log.cs               one line per request/delivery, console + broker.log
  tokens.json
  data/                  runtime, gitignored
  clients/
    requirements.txt     grpcio, grpcio-tools, protobuf
    gen.sh               protoc from ../Protos into publisher/ and subscriber/
    publisher/publisher.py
    subscriber/subscriber.py
  README.md              build + run instructions
```

## Contract (`broker.proto`)
Given service + `Message` verbatim, plus:
- `PublishRequest { topic, sender, body }` → `PublishReply { id, time }`
- `SubscribeRequest { topic }` → `stream Message`
- `ListTopicsRequest {}` → `ListTopicsReply { repeated TopicInfo topics }`, `TopicInfo { name, count }`

## Broker
- **Publish**: validate (non-empty topic/body, else `InvalidArgument`) → auth → under the topic's lock: `id = next++`, append, save to disk, enqueue to `Channel<Message>` (same lock ⇒ queue order = id order, no duplicate ids) → reply immediately.
- **DeliveryWorker** (`BackgroundService`): `await foreach` over the queue; for each subscriber of the topic `TryWrite` into its own channel; failed/closed → remove + log. One slow/dead subscriber never blocks others.
- **Subscribe**: register own channel, loop reading it → `responseStream.WriteAsync`, until `context.CancellationToken`; `finally` unregister + log.
- **ListTopics**: snapshot of name + count.
- **Persistence (Task 2)**: `data/<topic>.jsonl` = all messages of topic, one per line; write `*.tmp` then `File.Move(tmp, path, overwrite: true)`. On startup load all files, `next = max id + 1`.
- **Auth (Task 3)**: `tokens.json` = `{ "<token>": { "name": "teacher", "topics": ["grades"] } }`; the stored sender is the token's name. Read `authorization` metadata, strip `Bearer `. Missing/unknown → `RpcException(Unauthenticated)`, topic not allowed → `PermissionDenied`.
- **Errors/logging**: every handler wraps in try/catch → log + `RpcException`; never crashes. Log line: `time | client(context.Peer) | op | topic | id | result`.

## Python clients (async, dispatch-style)
- **publisher.py** `<broker> <topic> <name> [--token T]`: a daemon thread reads stdin into an `asyncio.Queue` (Ctrl+C never hangs); dispatch dict `{"/topics": list_topics, "/help": show_help}`, unknown `/x` → error, anything else → `Publish` with metadata `authorization: Bearer T`; print `#id` or the gRPC status code.
- **subscriber.py** `<broker> <topic>`: `async for m in stub.Subscribe(...)` → print `[grades] teacher: Lab 3 grades are online`; on `UNAVAILABLE` retry every 2 s (survives broker restarts).
- `gen.sh`: `python -m grpc_tools.protoc -I ../Protos --python_out=X --grpc_python_out=X ../Protos/broker.proto` for X in publisher, subscriber (avoids import-path hacks).

## Housekeeping
- `.gitignore`: `bin/ obj/ data/ __pycache__/ *_pb2*.py .venv/ broker.log`; `git rm -r --cached grpc/obj` (currently staged).
- README: `dotnet run --project grpc`, venv + `pip install -r`, `./gen.sh`, client commands.

## Verify
1. `dotnet build` clean; broker starts on :5000.
2. 2 subscribers + 2 publishers on `grades` → all messages, in order, unique ids; `/topics` shows counts.
3. Kill a subscriber mid-stream → others keep receiving.
4. Restart broker → ids continue, subscribers reconnect.
5. No token → UNAUTHENTICATED; wrong topic → PERMISSION_DENIED; good token → ok.
