using System.Net;

public sealed class MessageHandler : IPacketHandler
{
    public PacketType Type => PacketType.Msg;

    public Task HandleAsync(Packet packet, IPEndPoint from, CancellationToken ct)
    {
        Peers.Instance.Touch(packet.SessionId, packet.Username, from); // a message also proves the sender is alive
        Terminal.Instance.Chat(packet.Username, packet.Text!);
        return Task.CompletedTask;
    }
}
