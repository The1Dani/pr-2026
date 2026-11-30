using System.Diagnostics.CodeAnalysis;
using System.Net;
using System.Net.Sockets;
using CommandLine;

/// <summary>
/// Turns raw command-line arguments into validated <see cref="Settings"/>.
/// Syntax (required/unknown options, --help) is handled by CommandLineParser via <see cref="Options"/>;
/// semantic checks (name length, subnet, port range) are done here.
/// </summary>
public static class ArgumentParser
{
    /// <returns>
    /// true with <paramref name="settings"/> set when the client should start;
    /// false with the process <paramref name="exitCode"/> otherwise (0 for --help/--version, 1 for errors).
    /// Messages are already written to stderr.
    /// </returns>
    public static bool TryParse(string[] args, [NotNullWhen(true)] out Settings? settings, out int exitCode)
    {
        settings = null;
        exitCode = 1;

        var parsed = Parser.Default.ParseArguments<Options>(args);
        if (parsed is NotParsed<Options> notParsed)
        {
            if (notParsed.Errors.All(e => e.Tag is ErrorType.HelpRequestedError or ErrorType.VersionRequestedError))
                exitCode = 0;
            return false;
        }

        var errors = new List<string>();
        var options = parsed.Value;

        var name = options.Name.Trim();
        if (name.Length is 0 or > Packet.MaxUsernameLength)
            errors.Add($"--name must be 1–{Packet.MaxUsernameLength} characters");

        if (!IPNetwork.TryParse(options.Range, out var range) || range.BaseAddress.AddressFamily != AddressFamily.InterNetwork)
            errors.Add($"invalid --range: {options.Range} (expected an IPv4 subnet, e.g. 192.168.1.0/24)");

        if (options.Port is < 1 or > 65535)
            errors.Add($"invalid --port: {options.Port} (expected 1–65535)");

        if (options.Passphrase is { Length: 0 })
            errors.Add("--passphrase must not be empty");

        if (errors.Count > 0)
        {
            foreach (var error in errors)
                Console.Error.WriteLine(error);
            return false;
        }

        // Only the derived key is kept, never the passphrase itself.
        var key = options.Passphrase is null ? null : MessageCipher.DeriveKey(options.Passphrase);
        settings = new Settings(name, range, options.Port, options.Debug, key);
        exitCode = 0;
        return true;
    }
}
