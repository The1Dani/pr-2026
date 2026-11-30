using System.Net;
using System.Net.Sockets;
using System.Text;

/// <summary>
/// Owns the two UDP sockets:
///  - shared (well-known port, SO_REUSEADDR): every client on the host binds it, so it is only good for
///    receiving broadcasts – a unicast to a shared port reaches just one of the sockets bound to it;
///  - direct (port picked by the OS, ours alone): we SEND everything from it, so every frame's source
///    endpoint is our direct port. Peers store that endpoint and unicast (HELLO replies, DIRECT) straight to it.
/// The JSON never carries a port – the UDP header already does.
/// </summary>
public class Listener
{
    private readonly Socket _shared = new(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
    private readonly Socket _direct = new(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
    private readonly IPAddress _subnetBroadcast;
    // Both receive loops feed one dispatcher; handlers and UsernameGuard assume one packet at a time.
    private readonly SemaphoreSlim _dispatchGate = new(1, 1);

    private static Listener? _instance;
    private static readonly Lock _lock = new();

    public static Listener Instance =>
        _instance ?? throw new InvalidOperationException("Call Listener.Initialize first.");

    /// <summary>Well-known port shared by all clients; broadcasts go here.</summary>
    public int Port { get; }

    /// <summary>This client's own port; all our frames come from it, unicasts to us arrive on it.</summary>
    public int DirectPort { get; }

    /// <param name="subnetBroadcast">
    /// Our subnet's broadcast address. A frame sent to it (or to 255.255.255.255) counts as a broadcast;
    /// anything else is a unicast.
    /// </param>
    public static Listener Initialize(int port, IPAddress subnetBroadcast)
    {
        lock (_lock)
        {
            if (_instance is not null)
                throw new InvalidOperationException("Listener is already initialized.");

            _instance = new Listener(port, subnetBroadcast);
            return _instance;
        }
    }

    private Listener(int port, IPAddress subnetBroadcast)
    {
        _subnetBroadcast = subnetBroadcast;

        _shared.EnableBroadcast = true;
        _shared.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
        // IP_PKTINFO: tells us each datagram's destination address, so we can tell broadcast from unicast.
        _shared.SetSocketOption(SocketOptionLevel.IP, SocketOptionName.PacketInformation, true);
        // Must bind to Any: on Linux a socket bound to a unicast address never sees broadcasts.
        _shared.Bind(new IPEndPoint(IPAddress.Any, port));
        Port = port;

        _direct.EnableBroadcast = true; // we broadcast from it too
        _direct.SetSocketOption(SocketOptionLevel.IP, SocketOptionName.PacketInformation, true);
        _direct.Bind(new IPEndPoint(IPAddress.Any, 0)); // port 0 = let the OS pick a free one
        DirectPort = ((IPEndPoint)_direct.LocalEndPoint!).Port;
    }

    /// <summary>Sends from the direct socket, so the receiver sees our direct port as the source.</summary>
    public async Task SendAsync(byte[] data, IPEndPoint target, CancellationToken ct = default)
    {
        await _direct.SendToAsync(data, SocketFlags.None, target, ct);
        LogFrame(">>", target, data);
    }

    /// <summary>Debug-only dump of a raw frame: ">> to" for sent, "<< from" for received.</summary>
    private static void LogFrame(string direction, EndPoint peer, ReadOnlySpan<byte> frame, string? note = null)
    {
        var terminal = Terminal.Instance;
        if (!terminal.DebugEnabled) return; // skip the UTF-8 decode when debug is off

        var json = Encoding.UTF8.GetString(frame);
        terminal.Debug(note is null ? $"{direction} {peer} {json}" : $"{direction} {peer} {json}  ({note})");
    }

    private bool IsBroadcast(IPAddress destination) =>
        destination.Equals(_subnetBroadcast) || destination.Equals(IPAddress.Broadcast);

    /// <summary>Main loop: receives on both sockets until cancelled.</summary>
    public Task RunAsync(PacketDispatcher dispatcher, CancellationToken ct) =>
        Task.WhenAll(
            ReceiveLoopAsync(_shared, "shared", dispatcher, ct),
            ReceiveLoopAsync(_direct, "direct", dispatcher, ct));

    private async Task ReceiveLoopAsync(Socket socket, string name, PacketDispatcher dispatcher, CancellationToken ct)
    {
        var buffer = new byte[65_507];
        EndPoint any = new IPEndPoint(IPAddress.Any, 0);

        while (!ct.IsCancellationRequested)
        {
            SocketReceiveMessageFromResult result;
            try
            {
                result = await socket.ReceiveMessageFromAsync(buffer, SocketFlags.None, any, ct);
            }
            catch (SocketException e)
            {
                Terminal.Instance.Error($"receive failed ({name} socket): {e.Message}");
                continue;
            }

            var broadcast = IsBroadcast(result.PacketInformation.Address);
            var kind = $"{(broadcast ? "broadcast" : "unicast")} @{name}";

            var frame = buffer.AsSpan(0, result.ReceivedBytes);
            if (!Packet.TryParse(frame, out var packet))
            {
                LogFrame("<<", result.RemoteEndPoint, frame, $"{kind}, dropped: invalid");
                continue; // garbage / oversized message – drop silently
            }
            LogFrame("<<", result.RemoteEndPoint, frame, kind);

            await _dispatchGate.WaitAsync(ct);
            try
            {
                await dispatcher.DispatchAsync(packet, (IPEndPoint)result.RemoteEndPoint, broadcast, ct);
            }
            finally
            {
                _dispatchGate.Release();
            }
        }
    }
}
