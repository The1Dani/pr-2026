#!/bin/bash
# Regenerate the stubs after changing Protos/broker.proto.
set -e
cd "$(dirname "$0")"

sh clients/gen.sh   # Python: broker_pb2*.py into clients/publisher and clients/subscriber
dotnet build -v q   # C#: Grpc.Tools generates the server base class into obj/ during the build
