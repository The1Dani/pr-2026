using System.Net;
using System.Net.Sockets;

public static class Heartbeat
{
    /// <summary>
    /// One tick every <paramref name="interval"/>:
    ///  1. broadcast our heartbeat
    ///  2. drop peers that missed <paramref name="maxMissed"/> heartbeats
    /// Both steps share this timer, so they can't drift apart.
    /// </summary>
    public static async Task RunAsync(Peer self, IPEndPoint broadcast, TimeSpan interval, int maxMissed, CancellationToken ct)
    {
        var frame = new Packet(PacketType.Heartbeat, self.Id, self.Name).Serialize();
        using var timer = new PeriodicTimer(interval);

        do
        {
            try
            {
                await Listener.Instance.SendAsync(frame, broadcast, ct);
            }
            catch (SocketException e)
            {
                Terminal.Instance.Error($"heartbeat failed: {e.Message}");
            }

            Peers.Instance.Reap(interval, maxMissed);
        } while (await timer.WaitForNextTickAsync(ct));
    }
}
