using System.Net;
using System.Net.Sockets;

/// <summary>
/// HELLO handshake:
///  - broadcast HELLO = a peer just started → announce it and unicast our own HELLO back,
///    so it learns about us right away instead of waiting for our next heartbeat;
///  - unicast HELLO = a reply to our startup HELLO → add the peer silently, never reply (no ping-pong).
/// </summary>
public sealed class HelloHandler(Peer self) : IPacketHandler
{
    private readonly byte[] _reply = new Packet(PacketType.Hello, self.Id, self.Name).Serialize();

    public PacketType Type => PacketType.Hello;

    public async Task HandleAsync(Packet packet, IPEndPoint from, bool broadcast, CancellationToken ct)
    {
        Peers.Instance.Touch(packet.SessionId, packet.Username, from, announce: broadcast);
        if (!broadcast) return;

        try
        {
            await Listener.Instance.SendAsync(_reply, from, ct);
        }
        catch (SocketException e)
        {
            Terminal.Instance.Error($"HELLO reply to {packet.Username} failed: {e.Message}");
        }
    }
}
