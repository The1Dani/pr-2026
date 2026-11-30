/// <summary>/quit – same as Ctrl+C: cancels the session token, so Program sends BYE and exits.</summary>
public sealed class QuitCommand(CancellationTokenSource cts) : ICommand
{
    public string Name => "quit";

    public Task ExecuteAsync(string args, CancellationToken ct) => cts.CancelAsync();
}
