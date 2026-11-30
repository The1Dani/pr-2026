using System.Net;

public sealed class ByeHandler : IPacketHandler
{
    public PacketType Type => PacketType.Bye;

    public Task HandleAsync(Packet packet, IPEndPoint from, CancellationToken ct)
    {
        Peers.Instance.Remove(packet.SessionId, "left");
        return Task.CompletedTask;
    }
}
