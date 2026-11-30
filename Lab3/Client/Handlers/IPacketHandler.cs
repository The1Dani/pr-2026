using System.Net;

/// <summary>Handles one kind of packet. Add a new feature = add a new implementation + register it.</summary>
public interface IPacketHandler
{
    PacketType Type { get; }

    /// <param name="broadcast">true if the frame was sent to a broadcast address, false for unicast.</param>
    Task HandleAsync(Packet packet, IPEndPoint from, bool broadcast, CancellationToken ct);
}
