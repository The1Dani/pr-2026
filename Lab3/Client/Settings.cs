using System.Buffers.Binary;
using System.Net;

/// <summary>Validated startup settings – everything in here is already known to be correct.</summary>
/// <param name="Key">AES key for private messages (SHA-256 of the passphrase), or null = no encryption.</param>
public sealed record Settings(string Name, IPNetwork Range, int Port, bool Debug = false, byte[]? Key = null)
{
    /// <summary>192.168.1.0/24 → 192.168.1.255:port (network address with all host bits set).</summary>
    public IPEndPoint Broadcast { get; } = new(BroadcastOf(Range), Port);

    private static IPAddress BroadcastOf(IPNetwork range)
    {
        var network = BinaryPrimitives.ReadUInt32BigEndian(range.BaseAddress.GetAddressBytes());
        var hostMask = range.PrefixLength == 0 ? uint.MaxValue : (1u << (32 - range.PrefixLength)) - 1;

        var bytes = new byte[4];
        BinaryPrimitives.WriteUInt32BigEndian(bytes, network | hostMask);
        return new IPAddress(bytes);
    }
}
