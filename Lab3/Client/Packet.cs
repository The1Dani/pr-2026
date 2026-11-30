using System.Diagnostics.CodeAnalysis;
using System.Text;
using Newtonsoft.Json;

[JsonConverter(typeof(PacketTypeConverter))]
public enum PacketType
{
    Heartbeat = 1, // "HEARTBEAT"
    Msg,           // "MSG"
    Bye,           // "BYE"
    Hello,         // "HELLO"
    Direct         // "DIRECT" – private message, unicast to one peer
}

/// <summary>
/// One UDP datagram = one JSON frame, e.g.
/// {"type":"MSG","sessionId":"…","username":"Ana","text":"hi"}
/// Each property is the camelCase wire field of the same name.
/// </summary>
public sealed record Packet
{
    public const int MaxTextLength = 500;
    public const int MaxUsernameLength = 32;

    /// <summary>
    /// Limit for the "text" field on the wire. A DIRECT may carry an encrypted (longer, base64) text;
    /// its decrypted form is checked against <see cref="MaxTextLength"/> by the receiver.
    /// </summary>
    private static int MaxWireTextLength(PacketType type) =>
        type == PacketType.Direct ? MessageCipher.MaxEncodedLength : MaxTextLength;

    [JsonProperty("type", Required = Required.Always)]
    public PacketType Type { get; private init; }

    [JsonProperty("sessionId", Required = Required.Always)]
    public Guid SessionId { get; private init; }

    [JsonProperty("username", Required = Required.Always)]
    public string Username { get; private init; } = "";

    [JsonProperty("text", NullValueHandling = NullValueHandling.Ignore)]
    public string? Text { get; private init; }

    public Packet(PacketType type, Guid sessionId, string username, string? text = null)
    {
        Type = type;
        SessionId = sessionId;
        Username = username;
        Text = text;
    }

    // Deserialization goes through the [JsonProperty] names above, never through constructor-parameter
    // matching (which is looser than we want). Note: Newtonsoft matches field names case-insensitively;
    // the "type" value itself is case-sensitive (see PacketTypeConverter).
    [JsonConstructor]
    private Packet() { }

    public byte[] Serialize() => Encoding.UTF8.GetBytes(JsonConvert.SerializeObject(this));

    public static bool TryParse(ReadOnlySpan<byte> data, [NotNullWhen(true)] out Packet? packet)
    {
        try
        {
            packet = JsonConvert.DeserializeObject<Packet>(Encoding.UTF8.GetString(data));
        }
        catch (JsonException) // malformed JSON, missing required field, unknown type, bad GUID…
        {
            packet = null;
            return false;
        }

        var valid = packet is not null
                    && packet.SessionId != Guid.Empty
                    && !string.IsNullOrWhiteSpace(packet.Username)
                    && packet.Username.Length <= MaxUsernameLength
                    && (packet.Type is not (PacketType.Msg or PacketType.Direct)
                        || (!string.IsNullOrEmpty(packet.Text) && packet.Text.Length <= MaxWireTextLength(packet.Type)));

        if (!valid) packet = null;
        return valid;
    }
}

/// <summary>Maps PacketType ⇄ wire name. Case-sensitive: only "HEARTBEAT", "MSG", "BYE", "HELLO", "DIRECT" are accepted.</summary>
public sealed class PacketTypeConverter : JsonConverter<PacketType>
{
    private static readonly Dictionary<PacketType, string> ToWire = new()
    {
        [PacketType.Heartbeat] = "HEARTBEAT",
        [PacketType.Msg] = "MSG",
        [PacketType.Bye] = "BYE",
        [PacketType.Hello] = "HELLO",
        [PacketType.Direct] = "DIRECT",
    };

    private static readonly Dictionary<string, PacketType> FromWire =
        ToWire.ToDictionary(pair => pair.Value, pair => pair.Key, StringComparer.Ordinal);

    public override void WriteJson(JsonWriter writer, PacketType value, JsonSerializer serializer) =>
        writer.WriteValue(ToWire[value]);

    public override PacketType ReadJson(JsonReader reader, Type objectType, PacketType existingValue,
        bool hasExistingValue, JsonSerializer serializer)
    {
        if (reader.TokenType == JsonToken.String && FromWire.TryGetValue((string)reader.Value!, out var type))
            return type;

        throw new JsonSerializationException($"unknown packet type: {reader.Value}");
    }
}
