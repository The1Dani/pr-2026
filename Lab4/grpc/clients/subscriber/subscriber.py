"""Subscriber: shows every new message of one topic, in order, as it arrives.

usage: python subscriber.py <broker> <topic>
   eg: python subscriber.py localhost:5000 grades
"""
import argparse
import asyncio

import grpc

import broker_pb2
import broker_pb2_grpc

RETRY_SECONDS = 2


def show(message):
    print(f"[{message.topic}] {message.sender}: {message.body}", flush=True)


async def listen(broker, topic):
    """Keeps one Subscribe stream open, and opens a new one when the broker comes back."""
    while True:
        try:
            async with grpc.aio.insecure_channel(broker) as channel:
                stub = broker_pb2_grpc.BrokerStub(channel)
                async for message in stub.Subscribe(broker_pb2.SubscribeRequest(topic=topic)):
                    show(message)
            print("the broker closed the stream, reconnecting...", flush=True)
        except grpc.aio.AioRpcError as e:
            if e.code() == grpc.StatusCode.INVALID_ARGUMENT:
                print(f"error: {e.details()}")
                return
            print(f"broker not reachable ({e.code().name}), retrying in {RETRY_SECONDS}s", flush=True)
        await asyncio.sleep(RETRY_SECONDS)


def main():
    parser = argparse.ArgumentParser(description="Subscribe to a topic of the broker.")
    parser.add_argument("broker", help="address of the broker, eg localhost:5000")
    parser.add_argument("topic", help="topic to listen to, eg grades")
    args = parser.parse_args()

    print(f"listening to '{args.topic}' on {args.broker} (Ctrl+C to stop)", flush=True)
    try:
        asyncio.run(listen(args.broker, args.topic))
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
