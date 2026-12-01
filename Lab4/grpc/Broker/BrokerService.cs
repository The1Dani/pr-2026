using Broker.Grpc;
using Grpc.Core;

namespace Broker;

// The three calls of the contract. Each one: check the request, hand it to the
// right component, log the result. A bad request gets an RpcException, never a crash.
public class BrokerService(MessageStore store, Subscribers subscribers, TokenStore tokens, IHostApplicationLifetime app)
    : Grpc.Broker.BrokerBase
{
    public override Task<PublishReply> Publish(PublishRequest request, ServerCallContext context)
    {
        var peer = context.Peer;
        var topic = request.Topic;
        try
        {
            // Task 3: who is it (metadata "authorization: Bearer <token>"), and may they publish here?
            var publisher = tokens.FromHeader(context.RequestHeaders.GetValue("authorization"));
            if (publisher is null)
                throw Reject(peer, "Publish", topic, StatusCode.Unauthenticated, "missing or unknown token");
            peer = $"{peer} ({publisher.Name})";

            if (!MessageStore.IsValidTopic(topic))
                throw Reject(peer, "Publish", topic, StatusCode.InvalidArgument, "topic must be 1-64 of A-Z a-z 0-9 _ -");
            if (!publisher.MayPublishTo(topic))
                throw Reject(peer, "Publish", topic, StatusCode.PermissionDenied, $"{publisher.Name} may not publish to {topic}");
            if (string.IsNullOrWhiteSpace(request.Body))
                throw Reject(peer, "Publish", topic, StatusCode.InvalidArgument, "body is empty");

            // the sender is the name the token belongs to, so nobody can publish as somebody else
            var message = store.Append(topic, publisher.Name, request.Body);

            Log.Write(peer, "Publish", topic, message.Id.ToString(), "accepted");
            return Task.FromResult(new PublishReply { Id = message.Id, Time = message.Time });
        }
        catch (RpcException) { throw; }
        catch (Exception e)
        {
            throw Reject(peer, "Publish", topic, StatusCode.Internal, e.Message);
        }
    }

    public override async Task Subscribe(SubscribeRequest request, IServerStreamWriter<Message> stream, ServerCallContext context)
    {
        var peer = context.Peer;
        var topic = request.Topic;
        if (!MessageStore.IsValidTopic(topic))
            throw Reject(peer, "Subscribe", topic, StatusCode.InvalidArgument, "topic must be 1-64 of A-Z a-z 0-9 _ -");

        // stop when the client leaves, or when the broker shuts down (so the client can reconnect)
        using var stop = CancellationTokenSource.CreateLinkedTokenSource(context.CancellationToken, app.ApplicationStopping);

        var me = subscribers.Add(topic, peer);
        Log.Write(peer, "Subscribe", topic, "-", "ok");
        try
        {
            // ends on stop, or when the worker drops us (buffer completed)
            await foreach (var message in me.Buffer.Reader.ReadAllAsync(stop.Token))
            {
                await stream.WriteAsync(message);
                Log.Write(peer, "Deliver", topic, message.Id.ToString(), "ok");
            }
        }
        catch (OperationCanceledException) { } // the subscriber left, or the broker is stopping
        catch (Exception e)
        {
            Log.Write(peer, "Deliver", topic, "-", $"failed: {e.Message}");
        }
        finally
        {
            subscribers.Remove(topic, me.Id);
            Log.Write(peer, "Unsubscribe", topic, "-", "ok");
        }
    }

    public override Task<ListTopicsReply> ListTopics(ListTopicsRequest request, ServerCallContext context)
    {
        var reply = new ListTopicsReply();
        reply.Topics.AddRange(store.List());
        Log.Write(context.Peer, "ListTopics", "-", "-", $"ok: {reply.Topics.Count} topics");
        return Task.FromResult(reply);
    }

    private static RpcException Reject(string peer, string op, string topic, StatusCode code, string detail)
    {
        Log.Write(peer, op, topic == "" ? "-" : topic, "-", $"{code}: {detail}");
        return new RpcException(new Status(code, detail));
    }
}
