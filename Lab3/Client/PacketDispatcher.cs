using System.Net;

/// <summary>
/// Mediator between the transport (Listener) and the protocol logic (handlers).
/// The listener only knows "a packet arrived"; the dispatcher filters it (own echo, duplicate names)
/// and routes it by type.
/// </summary>
public sealed class PacketDispatcher
{
    private readonly Guid _selfId;
    private readonly UsernameGuard _names;
    private readonly Action<IPEndPoint> _onNameTaken;
    private readonly Dictionary<PacketType, IPacketHandler> _handlers;

    /// <param name="onNameTaken">Called when another client had our username first (with its address).</param>
    public PacketDispatcher(Guid selfId, UsernameGuard names, Action<IPEndPoint> onNameTaken,
        IEnumerable<IPacketHandler> handlers)
    {
        _selfId = selfId;
        _names = names;
        _onNameTaken = onNameTaken;
        // ToDictionary throws if two handlers claim the same type – catches wiring mistakes at startup.
        _handlers = handlers.ToDictionary(h => h.Type);
    }

    /// <param name="broadcast">true if the frame was sent to a broadcast address, false for unicast.</param>
    public async Task DispatchAsync(Packet packet, IPEndPoint from, bool broadcast, CancellationToken ct)
    {
        if (packet.SessionId == _selfId)
            return; // our own broadcast looping back

        switch (_names.Check(packet, broadcast))
        {
            case NameCheck.Drop:
                Terminal.Instance.Debug($"ignored {packet.Type} from {from}: name {packet.Username} is taken");
                return;
            case NameCheck.TakenBeforeUs:
                _onNameTaken(from);
                return;
        }

        if (!_handlers.TryGetValue(packet.Type, out var handler))
            return; // a type we don't support (yet)

        try
        {
            await handler.HandleAsync(packet, from, broadcast, ct);
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            // One bad handler must not kill the `receive` loop.
            Terminal.Instance.Error($"{packet.Type} handler failed: {e.Message}");
        }
    }
}
