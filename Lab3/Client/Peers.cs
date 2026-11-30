using System.Collections.Concurrent;
using System.Net;

public sealed class Peers
{
    private static readonly Lazy<Peers> _instance = new(() => new Peers());
    public static Peers Instance => _instance.Value;

    private readonly ConcurrentDictionary<Guid, Peer> _peers = new();

    private Peers() { }

    /// <summary>Snapshot of currently known peers.</summary>
    public ICollection<Peer> All => _peers.Values;

    /// <summary>The online peer called <paramref name="name"/> (case-insensitive), or null.</summary>
    public Peer? FindByName(string name) =>
        _peers.Values.FirstOrDefault(p => UsernameGuard.NameComparer.Equals(p.Name, name));

    /// <summary>
    /// Registers or refreshes a peer. Prints "joined" for a new peer only when <paramref name="announce"/> is true,
    /// i.e. it sent a broadcast HELLO (it really just started). Peers first seen through a HELLO reply, a heartbeat
    /// or a message were already online before us, so they are added silently.
    /// </summary>
    public void Touch(Guid id, string name, IPEndPoint endPoint, bool announce = false)
    {
        while (true)
        {
            if (_peers.TryGetValue(id, out var existing))
            {
                existing.Touch(endPoint);
                return;
            }

            var peer = new Peer(name, id, endPoint);
            if (_peers.TryAdd(id, peer))
            {
                if (announce)
                    Terminal.Instance.Info($"{peer} joined");
                return;
            }
        }
    }

    /// <summary>true if a peer other than <paramref name="exceptId"/> already uses <paramref name="name"/>.</summary>
    public bool IsNameTaken(string name, Guid exceptId) =>
        _peers.Values.Any(p => p.Id != exceptId && UsernameGuard.NameComparer.Equals(p.Name, name));

    public void Remove(Guid id, string reason)
    {
        if (_peers.TryRemove(id, out var peer))
            Terminal.Instance.Info($"{peer} {reason}");
    }

    /// <summary>
    /// Drops peers that have missed <paramref name="maxMissed"/> heartbeats in a row.
    /// Called by <see cref="Heartbeat"/> once per tick, after it sends our own heartbeat.
    /// </summary>
    public void Reap(TimeSpan heartbeatInterval, int maxMissed)
    {
        var now = DateTime.UtcNow;
        foreach (var (id, peer) in _peers)
        {
            var missed = (int)((now - peer.LastSeen) / heartbeatInterval);
            if (missed >= maxMissed)
                Remove(id, $"left (missed {missed} heartbeats)");
        }
    }
}
