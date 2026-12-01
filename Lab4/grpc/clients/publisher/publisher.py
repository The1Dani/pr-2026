"""Publisher: publishes every line the user types to one topic.

usage: python publisher.py <broker> <topic> <name> --token <token>
   eg: python publisher.py localhost:5000 grades teacher --token teacher-7f3a9c
       (or set BROKER_TOKEN instead of --token)

commands:  /topics   the topics of the broker and their sizes
           /help     this list
           /quit     exit (Ctrl+D works too)
anything else is published as a message.
"""
import argparse
import asyncio
import os
import sys
import threading

import grpc

import broker_pb2
import broker_pb2_grpc

TIMEOUT_SECONDS = 5


# ---- commands: each one is async (stub, args, line) ----

async def publish(stub, args, line):
    request = broker_pb2.PublishRequest(topic=args.topic, sender=args.name, body=line)
    metadata = [("authorization", f"Bearer {args.token}")] if args.token else None
    reply = await stub.Publish(request, metadata=metadata, timeout=TIMEOUT_SECONDS)
    print(f"  published #{reply.id}")


async def list_topics(stub, args, line):
    reply = await stub.ListTopics(broker_pb2.ListTopicsRequest(), timeout=TIMEOUT_SECONDS)
    if not reply.topics:
        print("  no topics yet")
    for t in reply.topics:
        print(f"  {t.name}: {t.count} messages")


async def show_help(stub, args, line):
    print(HELP)


async def unknown(stub, args, line):
    print(f"  unknown command {line}, try /help")


HELP = """  /topics   the topics of the broker and their sizes
  /help     this list
  /quit     exit (Ctrl+D works too)
  anything else is published as a message"""

COMMANDS = {
    "/topics": list_topics,
    "/help": show_help,
}


# ---- input: a background thread reads stdin and hands the lines to asyncio ----

def read_lines_in_background(loop, lines):
    def read():
        for line in sys.stdin:
            loop.call_soon_threadsafe(lines.put_nowait, line.strip())
        loop.call_soon_threadsafe(lines.put_nowait, None)  # end of input (Ctrl+D)

    # daemon: does not keep the program alive after /quit or Ctrl+C
    threading.Thread(target=read, daemon=True).start()


async def run(args):
    lines = asyncio.Queue()
    read_lines_in_background(asyncio.get_running_loop(), lines)

    async with grpc.aio.insecure_channel(args.broker) as channel:
        stub = broker_pb2_grpc.BrokerStub(channel)
        while (line := await lines.get()) is not None:
            if line == "/quit":
                break
            if not line:
                continue
            if line.startswith("/"):
                handler = COMMANDS.get(line.split()[0], unknown)
            else:
                handler = publish
            try:
                await handler(stub, args, line)
            except grpc.aio.AioRpcError as e:
                print(f"  error: {e.code().name}: {e.details()}")


def main():
    parser = argparse.ArgumentParser(description="Publish the lines you type to a topic of the broker.")
    parser.add_argument("broker", help="address of the broker, eg localhost:5000")
    parser.add_argument("topic", help="topic to publish to, eg grades")
    parser.add_argument("name", help="your name, shown as the sender")
    parser.add_argument("--token", default=os.environ.get("BROKER_TOKEN"),
                        help="publish token from the broker's tokens.json (default: $BROKER_TOKEN)")
    args = parser.parse_args()

    print(f"publishing to '{args.topic}' on {args.broker} as {args.name}; /help for commands", flush=True)
    try:
        asyncio.run(run(args))
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
