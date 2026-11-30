using System.Net;

public sealed class ByeHandler : IPacketHandler
{
    public PacketType Type => PacketType.Bye;

    public Task HandleAsync(Packet packet, IPEndPoint from, bool broadcast, CancellationToken ct)
    {
        Peers.Instance.Remove(packet.SessionId, "left");
        return Task.CompletedTask;
    }
}
