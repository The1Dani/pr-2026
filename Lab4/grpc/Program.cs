using System.Threading.Channels;
using Broker;
using Broker.Grpc;

var port = args.Length > 0 ? int.Parse(args[0]) : 5000;

var builder = WebApplication.CreateBuilder(args);
builder.Logging.ClearProviders(); // the broker writes its own log (Log.cs)

// gRPC runs over HTTP/2; without TLS the server must be told to speak only HTTP/2 (h2c)
builder.Configuration["Kestrel:Endpoints:Grpc:Url"] = $"http://0.0.0.0:{port}";
builder.Configuration["Kestrel:Endpoints:Grpc:Protocols"] = "Http2";

builder.Services.AddGrpc(); // Grpc.AspNetCore

// the queue between the publishes (producers) and the DeliveryWorker (consumer)
builder.Services.AddSingleton(Channel.CreateUnbounded<Message>(new UnboundedChannelOptions { SingleReader = true }));
builder.Services.AddSingleton<MessageStore>();
builder.Services.AddSingleton<Subscribers>();
builder.Services.AddSingleton<TokenStore>();
builder.Services.AddHostedService<DeliveryWorker>();

var app = builder.Build();
app.MapGrpcService<BrokerService>(); // gRPC only: no HTTP API
// load data/ and tokens.json now, not on the first request
app.Services.GetRequiredService<MessageStore>();
app.Services.GetRequiredService<TokenStore>();

Log.Write("broker", "-", "-", "-", $"listening on :{port}");
app.Run();
