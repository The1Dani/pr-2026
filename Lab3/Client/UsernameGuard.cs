/// <summary>
/// Keeps usernames unique (compared case-insensitively) on the network.
///
/// Who is "second"? A client that starts always broadcasts HELLO first, so:
///  - a broadcast HELLO with OUR name comes from a newer client → we keep our name and ignore that session;
///  - any other frame with our name (HELLO reply, HEARTBEAT, MSG) while we are still in our startup window
///    means someone had the name before us → we are the duplicate and must exit.
/// A packet whose name belongs to another known peer is dropped, so the list never holds two of a name.
/// Only called from the receive loop, so no locking is needed.
/// </summary>
public sealed class UsernameGuard(Peer self, TimeSpan startupWindow)
{
    public static readonly StringComparer NameComparer = StringComparer.OrdinalIgnoreCase;

    private readonly DateTime _startedAt = DateTime.UtcNow;
    private readonly HashSet<Guid> _newerDuplicates = [];

    public NameCheck Check(Packet packet, bool broadcast)
    {
        if (!NameComparer.Equals(packet.Username, self.Name))
            return Peers.Instance.IsNameTaken(packet.Username, packet.SessionId) ? NameCheck.Drop : NameCheck.Accept;

        if (_newerDuplicates.Contains(packet.SessionId))
            return NameCheck.Drop;

        var inStartupWindow = DateTime.UtcNow - _startedAt < startupWindow;
        var isNewcomer = packet.Type == PacketType.Hello && broadcast;
        if (inStartupWindow && !isNewcomer)
            return NameCheck.TakenBeforeUs;

        // It started after us (or we missed its HELLO but have been online longer): the name stays ours.
        _newerDuplicates.Add(packet.SessionId);
        return NameCheck.Drop;
    }
}

public enum NameCheck
{
    /// <summary>Name is free or already belongs to this session – handle the packet.</summary>
    Accept,
    /// <summary>Name belongs to someone else – ignore the packet.</summary>
    Drop,
    /// <summary>Another client had our name before we started – we must exit.</summary>
    TakenBeforeUs,
}
