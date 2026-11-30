/// <summary>/users – lists everyone currently online, us first.</summary>
public sealed class UsersCommand(Peer self) : ICommand
{
    public string Name => "users";

    public Task ExecuteAsync(string args, CancellationToken ct)
    {
        var peers = Peers.Instance.All.OrderBy(p => p.Name, StringComparer.OrdinalIgnoreCase).ToList();
        var terminal = Terminal.Instance;

        terminal.Info($"{peers.Count + 1} online:");
        terminal.Info($"  {self.Name} (you)");
        foreach (var peer in peers)
            terminal.Info($"  {peer}");

        return Task.CompletedTask;
    }
}
