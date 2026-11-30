using System.Net;

/// <summary>
/// DIRECT = a private message (/msg), always unicast to its one recipient. A DIRECT that arrives as a
/// broadcast wasn't addressed to us specifically (everyone got it), so it is dropped.
/// With a <paramref name="cipher"/> (we have a passphrase) the text is decrypted; without one it is shown as-is.
/// </summary>
public sealed class DirectHandler(Peer self, MessageCipher? cipher) : IPacketHandler
{
    public PacketType Type => PacketType.Direct;

    public Task HandleAsync(Packet packet, IPEndPoint from, bool broadcast, CancellationToken ct)
    {
        var terminal = Terminal.Instance;
        if (broadcast)
        {
            terminal.Debug($"dropped DIRECT from {from}: it was broadcast, not unicast");
            return Task.CompletedTask;
        }

        Peers.Instance.Touch(packet.SessionId, packet.Username, from); // proves the sender is alive

        if (cipher is null)
        {
            terminal.Direct(packet.Username, "you", packet.Text!);
        }
        else if (!cipher.TryDecrypt(packet.Text!, packet.SessionId, self.Id, out var text))
        {
            // Wrong passphrase, the sender has none (plain text), or it was meant for someone else / another sender.
            terminal.Direct(packet.Username, "you [could not decrypt]", packet.Text!);
        }
        else if (text.Length > Packet.MaxTextLength)
        {
            terminal.Debug($"dropped DIRECT from {from}: decrypted text is {text.Length}/{Packet.MaxTextLength} chars");
        }
        else
        {
            terminal.Direct(packet.Username, "you", text);
        }

        return Task.CompletedTask;
    }
}
