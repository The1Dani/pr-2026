/// <summary>
/// /msg &lt;username&gt; &lt;text&gt; – direct message: a DIRECT frame, unicast to that peer only.
/// The text is encrypted when we have a passphrase (<paramref name="cipher"/> not null).
/// </summary>
public sealed class MsgCommand(Peer self, MessageCipher? cipher) : ICommand
{
    public string Name => "msg";

    public async Task ExecuteAsync(string args, CancellationToken ct)
    {
        var terminal = Terminal.Instance;
        var parts = args.Split(' ', 2, StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);
        if (parts.Length < 2)
        {
            terminal.Error("usage: /msg <username> <text>");
            return;
        }

        var (name, text) = (parts[0], parts[1]);
        if (UsernameGuard.NameComparer.Equals(name, self.Name))
        {
            terminal.Error("you can't message yourself");
            return;
        }

        var peer = Peers.Instance.FindByName(name);
        if (peer is null)
        {
            terminal.Error($"{name} is not online (see /users)");
            return;
        }

        // The whole input line is already ≤ Packet.MaxTextLength, so the text part always fits
        // (encrypted, it stays within MessageCipher.MaxEncodedLength).
        var wireText = cipher?.Encrypt(text, self.Id, peer.Id) ?? text;
        var frame = new Packet(PacketType.Direct, self.Id, self.Name, wireText).Serialize();
        if (await peer.WriteAsync(frame, ct))
            terminal.Direct(self.Name, peer.Name, text);
    }
}
