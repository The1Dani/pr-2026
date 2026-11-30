using System.Net;
using System.Net.Sockets;

if (!ArgumentParser.TryParse(args, out var settings, out var exitCode))
    return exitCode;

var broadcast = settings.Broadcast;
var localIp = LocalAddressFor(broadcast);

var listener = Listener.Initialize(settings.Port);
var self = Peer.New(settings.Name, new IPEndPoint(localIp, listener.Port));
var terminal = Terminal.Instance;
terminal.DebugEnabled = settings.Debug;

var dispatcher = new PacketDispatcher(self.Id,
[
    new HeartbeatHandler(),
    new MessageHandler(),
    new ByeHandler(),
]);

using var cts = new CancellationTokenSource();
Console.CancelKeyPress += (_, e) =>
{
    e.Cancel = true;
    cts.Cancel();
};

terminal.Info($"you are {self.Name} [{self.Id}] at {self.EndPoint}, broadcasting to {settings.Range} via {broadcast}");

var background = Task.WhenAll(
    listener.RunAsync(dispatcher, cts.Token),
    Heartbeat.RunAsync(self, broadcast, HeartbeatInterval, MaxMissedHeartbeats, cts.Token));

try
{
    await foreach (var text in terminal.ReadLinesAsync(cts.Token))
    {
        var frame = new Packet(PacketType.Msg, self.Id, self.Name, text).Serialize();
        try
        {
            await listener.SendAsync(frame, broadcast, cts.Token);
            terminal.Chat(self.Name, text, own: true);
        }
        catch (SocketException e)
        {
            terminal.Error($"message not sent: {e.Message}");
        }
    }
}
catch (OperationCanceledException)
{
    // Ctrl+C
}

await cts.CancelAsync(); // also stops background loops when stdin hit EOF
await listener.SendAsync(new Packet(PacketType.Bye, self.Id, self.Name).Serialize(), broadcast);

try
{
    await background;
}
catch (OperationCanceledException)
{
}

terminal.Info("bye");
return 0;

static partial class Program
{
    private static readonly TimeSpan HeartbeatInterval = TimeSpan.FromMilliseconds(500);
    private const int MaxMissedHeartbeats = 3;

    /// <summary>
    /// Asks the OS which local address it would use to reach <paramref name="target"/>.
    /// Connecting a UDP socket only picks a route – nothing is sent.
    /// </summary>
    private static IPAddress LocalAddressFor(IPEndPoint target)
    {
        try
        {
            using var probe = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
            probe.EnableBroadcast = true;
            probe.Connect(target);
            return ((IPEndPoint)probe.LocalEndPoint!).Address;
        }
        catch (SocketException)
        {
            return IPAddress.Any; // no route to that range – still works, we just don't know our IP
        }
    }
}
