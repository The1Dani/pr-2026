using System.Net;
using System.Net.Sockets;

if (!ArgumentParser.TryParse(args, out var settings, out var exitCode))
    return exitCode;

var broadcast = settings.Broadcast;
var localIp = LocalAddressFor(broadcast);

var listener = Listener.Initialize(settings.Port, broadcast.Address);
// Our endpoint as peers see it: frames leave from the direct socket.
var self = Peer.New(settings.Name, new IPEndPoint(localIp, listener.DirectPort));
var terminal = Terminal.Instance;
terminal.DebugEnabled = settings.Debug;

using var cts = new CancellationTokenSource();
Console.CancelKeyPress += (_, e) =>
{
    e.Cancel = true;
    cts.Cancel();
};

// null = no passphrase: private messages are sent and shown as plain text.
var cipher = settings.Key is null ? null : new MessageCipher(settings.Key);

var nameTaken = false;
var dispatcher = new PacketDispatcher(self.Id, new UsernameGuard(self, StartupWindow),
    onNameTaken: from =>
    {
        if (nameTaken) return; // several of its frames may arrive before we stop
        nameTaken = true;
        terminal.Error($"the name {self.Name} is already used by {from.Address}, restart with another --name");
        cts.Cancel();
    },
    [
        new HelloHandler(self),
        new HeartbeatHandler(),
        new MessageHandler(),
        new DirectHandler(self, cipher),
        new ByeHandler(),
    ]);

var commands = new CommandDispatcher(
[
    new UsersCommand(self),
    new MsgCommand(self, cipher),
    new QuitCommand(cts),
]);

terminal.Info($"you are {self.Name} [{self.Id}] at {localIp} (shared :{listener.Port}, direct :{listener.DirectPort}), " +
              $"broadcasting to {settings.Range} via {broadcast}");
terminal.Info(cipher is null
    ? "private messages: NOT encrypted (no --passphrase)"
    : "private messages: encrypted (AES-256-GCM)");

// Start receiving before announcing ourselves, so no HELLO reply is missed.
var listening = listener.RunAsync(dispatcher, cts.Token);
try
{
    await listener.SendAsync(new Packet(PacketType.Hello, self.Id, self.Name).Serialize(), broadcast, cts.Token);
}
catch (SocketException e)
{
    terminal.Error($"HELLO failed: {e.Message}");
}

var background = Task.WhenAll(
    listening,
    Heartbeat.RunAsync(self, broadcast, HeartbeatInterval, MaxMissedHeartbeats, cts.Token));

try
{
    await foreach (var text in terminal.ReadLinesAsync(cts.Token))
    {
        if (CommandDispatcher.IsCommand(text))
        {
            await commands.ExecuteAsync(text, cts.Token);
            continue;
        }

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
    // Ctrl+C, /quit, or our name is taken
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
return nameTaken ? 1 : 0;

static partial class Program
{
    private static readonly TimeSpan HeartbeatInterval = TimeSpan.FromSeconds(5);
    private const int MaxMissedHeartbeats = 3;

    /// <summary>
    /// How long after startup a same-name peer means "we are the duplicate". Two heartbeats, so we hear
    /// the original owner even if one of its heartbeats is lost.
    /// </summary>
    private static readonly TimeSpan StartupWindow = HeartbeatInterval * 2;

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
