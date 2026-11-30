using System.Net;

/// <summary>Handles one kind of packet. Add a new feature = add a new implementation + register it.</summary>
public interface IPacketHandler
{
    PacketType Type { get; }

    Task HandleAsync(Packet packet, IPEndPoint from, CancellationToken ct);
}
