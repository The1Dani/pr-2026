/// <summary>
/// A local command typed as "/name [args]". Add a command = add an implementation + register it in Program.cs.
/// </summary>
public interface ICommand
{
    /// <summary>Name without the leading slash, e.g. "users".</summary>
    string Name { get; }

    Task ExecuteAsync(string args, CancellationToken ct);
}
