using System.Text.Json;

namespace Broker;

// The known publishers (Task 3), read once from tokens.json:
//   { "<token>": { "name": "teacher", "topics": ["grades", "news"] }, ... }
// Only read after loading, so it is safe to share between requests.
public class TokenStore
{
    public const string FilePath = "tokens.json";

    public record Publisher(string Name, string[] Topics)
    {
        public bool MayPublishTo(string topic) => Topics?.Contains(topic) ?? false; // "topics" may be missing in the file
    }

    private readonly Dictionary<string, Publisher> _byToken;

    public TokenStore()
    {
        if (!File.Exists(FilePath))
        {
            _byToken = [];
            Log.Write("broker", "Tokens", "-", "-", $"no {FilePath}: nobody may publish");
            return;
        }
        var options = new JsonSerializerOptions { PropertyNameCaseInsensitive = true };
        _byToken = JsonSerializer.Deserialize<Dictionary<string, Publisher>>(File.ReadAllText(FilePath), options) ?? [];
        Log.Write("broker", "Tokens", "-", "-", $"{_byToken.Count} publishers loaded");
    }

    // the publisher of "Bearer <token>", or null when the header is missing, malformed or unknown
    public Publisher? FromHeader(string? authorization)
    {
        const string prefix = "Bearer ";
        if (authorization is null || !authorization.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
            return null;
        return _byToken.GetValueOrDefault(authorization[prefix.Length..].Trim());
    }
}
