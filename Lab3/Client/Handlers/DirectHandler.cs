using System.Net;

/// <summary>
/// DIRECT = a private message (/msg), always unicast to its one recipient. A DIRECT that arrives as a
/// broadcast wasn't addressed to us specifically (everyone got it), so it is dropped.
/// </summary>
public sealed class DirectHandler : IPacketHandler
{
    public PacketType Type => PacketType.Direct;

    public Task HandleAsync(Packet packet, IPEndPoint from, bool broadcast, CancellationToken ct)
    {
        if (broadcast)
        {
            Terminal.Instance.Debug($"dropped DIRECT from {from}: it was broadcast, not unicast");
            return Task.CompletedTask;
        }

        Peers.Instance.Touch(packet.SessionId, packet.Username, from); // proves the sender is alive
        Terminal.Instance.Direct(packet.Username, "you", packet.Text!);
        return Task.CompletedTask;
    }
}
