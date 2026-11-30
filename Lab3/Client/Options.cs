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
}
