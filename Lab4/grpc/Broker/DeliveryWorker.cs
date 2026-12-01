using System.Threading.Channels;
using Broker.Grpc;

namespace Broker;

// The consumer of the queue (the publishes are the producers).
// Takes the messages out in order and drops each one into the buffer of every
// subscriber of its topic. It never waits for the network: the Subscribe call
// of each subscriber writes its own buffer to its own stream.
public class DeliveryWorker(Channel<Message> queue, Subscribers subscribers) : BackgroundService
{
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        await foreach (var message in queue.Reader.ReadAllAsync(stoppingToken))
        {
            foreach (var s in subscribers.Of(message.Topic))
            {
                if (s.Buffer.Writer.TryWrite(message)) continue;

                // buffer full (subscriber too slow) or closed (subscriber gone)
                subscribers.Remove(message.Topic, s.Id);
                Log.Write(s.Peer, "Deliver", message.Topic, message.Id.ToString(), "failed: subscriber dropped");
            }
        }
    }
}
