using CommandLine;

public sealed class Options
{
    [Option('n', "name", Required = true, HelpText = "Your display name (max 32 characters).")]
    public string Name { get; set; } = "";

    [Option('r', "range", Required = true, HelpText = "IPv4 subnet to chat on, e.g. 192.168.1.0/24.")]
    public string Range { get; set; } = "";

    [Option('p', "port", Default = 5656, HelpText = "UDP port shared by all clients.")]
    public int Port { get; set; }

    [Option('d', "debug", HelpText = "Print every JSON frame sent and received.")]
    public bool Debug { get; set; }

    [Option('k', "passphrase", HelpText = "Encrypt private /msg messages (AES-256, key = SHA-256 of this). " +
                                          "Without it, private messages are sent and shown as plain text.")]
    public string? Passphrase { get; set; }
}
