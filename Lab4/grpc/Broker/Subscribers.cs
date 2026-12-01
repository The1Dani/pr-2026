using System.Collections.Concurrent;
using System.Threading.Channels;
using Broker.Grpc;

namespace Broker;

// Who listens to what: topic -> (subscriber id -> subscriber).
// Every subscriber has its own buffer, so a slow one never holds up the others.
public class Subscribers
{
    public const int BufferSize = 1000; // a subscriber this far behind is dropped

    public record Subscriber(Guid Id, string Peer, Channel<Message> Buffer);

    private readonly ConcurrentDictionary<string, ConcurrentDictionary<Guid, Subscriber>> _byTopic = new();

    public Subscriber Add(string topic, string peer)
    {
        var buffer = Channel.CreateBounded<Message>(new BoundedChannelOptions(BufferSize) { SingleReader = true });
        var subscriber = new Subscriber(Guid.NewGuid(), peer, buffer);
        _byTopic.GetOrAdd(topic, _ => new()).TryAdd(subscriber.Id, subscriber);
        return subscriber;
    }

    public void Remove(string topic, Guid id)
    {
        if (_byTopic.TryGetValue(topic, out var subs) && subs.TryRemove(id, out var s))
            s.Buffer.Writer.TryComplete(); // ends the Subscribe loop, if it is still running
    }

    public ICollection<Subscriber> Of(string topic) =>
        _byTopic.TryGetValue(topic, out var subs) ? subs.Values : [];
}
