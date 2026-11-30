using System.Net;

public sealed class HeartbeatHandler : IPacketHandler
{
    public PacketType Type => PacketType.Heartbeat;

    public Task HandleAsync(Packet packet, IPEndPoint from, CancellationToken ct)
    {
        Peers.Instance.Touch(packet.SessionId, packet.Username, from);
        return Task.CompletedTask;
    }
}
