#!/bin/sh
# Generates the Python code of the shared contract (../Protos/broker.proto)
# into each client folder: broker_pb2.py (messages) and broker_pb2_grpc.py (stub),
# broker_pb2.pyi (types, for the editor).
cd "$(dirname "$0")"
for dir in publisher subscriber; do
  python -m grpc_tools.protoc -I ../Protos --python_out="$dir" --pyi_out="$dir" --grpc_python_out="$dir" ../Protos/broker.proto
done
