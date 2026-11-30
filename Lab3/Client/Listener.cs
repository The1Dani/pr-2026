using System.Net;
using System.Net.Sockets;
using System.Text;

/// <summary>
/// Owns the single UDP socket. Heartbeats and chat messages are both broadcast to the
/// well-known port; SO_REUSEADDR lets several clients share it (broadcasts reach every one).
/// HELLO replies are the only unicast frames.
/// </summary>
public class Listener
{
    private readonly Socket _socket = new(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
    private readonly IPAddress _subnetBroadcast;

    private static Listener? _instance;
    private static readonly Lock _lock = new();

    public static Listener Instance =>
        _instance ?? throw new InvalidOperationException("Call Listener.Initialize first.");

    public int Port { get; }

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
        Port = port;
        _subnetBroadcast = subnetBroadcast;
        _socket.EnableBroadcast = true;
        _socket.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
        // IP_PKTINFO: tells us each datagram's destination address, so we can tell broadcast from unicast.
        _socket.SetSocketOption(SocketOptionLevel.IP, SocketOptionName.PacketInformation, true);
        // Must bind to Any: on Linux a socket bound to a unicast address never sees broadcasts.
        _socket.Bind(new IPEndPoint(IPAddress.Any, port));
    }

    public async Task SendAsync(byte[] data, IPEndPoint target, CancellationToken ct = default)
    {
        await _socket.SendToAsync(data, SocketFlags.None, target, ct);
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

    /// <summary>Main loop: receives frames until cancelled.</summary>
    public async Task RunAsync(PacketDispatcher dispatcher, CancellationToken ct)
    {
        var buffer = new byte[65_507];
        EndPoint any = new IPEndPoint(IPAddress.Any, 0);

        while (!ct.IsCancellationRequested)
        {
            SocketReceiveMessageFromResult result;
            try
            {
                result = await _socket.ReceiveMessageFromAsync(buffer, SocketFlags.None, any, ct);
            }
            catch (SocketException e)
            {
                Terminal.Instance.Error($"receive failed: {e.Message}");
                continue;
            }

            var broadcast = IsBroadcast(result.PacketInformation.Address);
            var kind = broadcast ? "broadcast" : "unicast";

            var frame = buffer.AsSpan(0, result.ReceivedBytes);
            if (!Packet.TryParse(frame, out var packet))
            {
                LogFrame("<<", result.RemoteEndPoint, frame, $"{kind}, dropped: invalid");
                continue; // garbage / oversized message – drop silently
            }
            LogFrame("<<", result.RemoteEndPoint, frame, kind);

            await dispatcher.DispatchAsync(packet, (IPEndPoint)result.RemoteEndPoint, broadcast, ct);
        }
    }
}
