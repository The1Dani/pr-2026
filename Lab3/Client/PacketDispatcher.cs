using System.Net;

/// <summary>
/// Mediator between the transport (Listener) and the protocol logic (handlers).
/// The listener only knows "a packet arrived"; the dispatcher routes it by type.
/// </summary>
public sealed class PacketDispatcher
{
    private readonly Guid _selfId;
    private readonly Dictionary<PacketType, IPacketHandler> _handlers;

    public PacketDispatcher(Guid selfId, IEnumerable<IPacketHandler> handlers)
    {
        _selfId = selfId;
        // ToDictionary throws if two handlers claim the same type – catches wiring mistakes at startup.
        _handlers = handlers.ToDictionary(h => h.Type);
    }

    public async Task DispatchAsync(Packet packet, IPEndPoint from, CancellationToken ct)
    {
        if (packet.SessionId == _selfId)
            return; // our own broadcast looping back

        if (!_handlers.TryGetValue(packet.Type, out var handler))
            return; // a type we don't support (yet)

        try
        {
            await handler.HandleAsync(packet, from, ct);
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            // One bad handler must not kill the `receive` loop.
            Terminal.Instance.Error($"{packet.Type} handler failed: {e.Message}");
        }
    }
}
