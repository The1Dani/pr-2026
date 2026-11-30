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

    /// <summary>Registers or refreshes a peer. Prints a line when a new one joins.</summary>
    public void Touch(Guid id, string name, IPEndPoint endPoint)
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
                Terminal.Instance.Info($"{peer} joined");
                return;
            }
        }
    }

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
