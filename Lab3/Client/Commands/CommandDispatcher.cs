/// <summary>Routes input lines that start with '/' to the matching <see cref="ICommand"/>.</summary>
public sealed class CommandDispatcher
{
    public const char Prefix = '/';

    private readonly Dictionary<string, ICommand> _commands;

    public CommandDispatcher(IEnumerable<ICommand> commands)
    {
        // ToDictionary throws if two commands share a name – catches wiring mistakes at startup.
        _commands = commands.ToDictionary(c => c.Name, StringComparer.OrdinalIgnoreCase);
    }

    public static bool IsCommand(string line) => line.StartsWith(Prefix);

    /// <param name="line">The whole input line, including the leading '/'.</param>
    public async Task ExecuteAsync(string line, CancellationToken ct)
    {
        var parts = line[1..].Split(' ', 2, StringSplitOptions.TrimEntries);
        var name = parts[0];
        var args = parts.Length > 1 ? parts[1] : "";

        if (!_commands.TryGetValue(name, out var command))
        {
            var known = string.Join(", ", _commands.Keys.Order().Select(k => Prefix + k));
            Terminal.Instance.Error($"unknown command {Prefix}{name} (known: {known})");
            return;
        }

        try
        {
            await command.ExecuteAsync(args, ct);
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            Terminal.Instance.Error($"{Prefix}{command.Name} failed: {e.Message}");
        }
    }
}
