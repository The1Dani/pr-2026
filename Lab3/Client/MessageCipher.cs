using System.Diagnostics.CodeAnalysis;
using System.Security.Cryptography;
using System.Text;

/// <summary>
/// Encrypts private (/msg) texts with AES-256-GCM. The key is SHA-256(passphrase).
/// Wire form of an encrypted text: base64(nonce[12] ‖ ciphertext ‖ tag[16]).
/// The GCM tag makes a wrong key (or a plain-text message) fail cleanly instead of yielding garbage.
/// The sender's and recipient's session ids are authenticated too (associated data, not sent in the blob –
/// the receiver takes them from the packet's sessionId and its own id).
/// </summary>
public sealed class MessageCipher(byte[] key)
{
    private const int NonceSize = 12;
    private const int TagSize = 16;

    /// <summary>
    /// Longest encrypted text: a MaxTextLength-char message is at most 3 UTF-8 bytes per char
    /// (a surrogate pair = 2 chars → 4 bytes), plus nonce and tag, then base64 (4 chars per 3 bytes, padded).
    /// </summary>
    public const int MaxEncodedLength = (Packet.MaxTextLength * 3 + NonceSize + TagSize + 2) / 3 * 4;

    /// <summary>SHA-256 of the UTF-8 passphrase = a 32-byte AES-256 key.</summary>
    public static byte[] DeriveKey(string passphrase) => SHA256.HashData(Encoding.UTF8.GetBytes(passphrase));

    /// <summary>
    /// Authenticated but not encrypted: binds the ciphertext to "from this session, to that session".
    /// A message replayed to another recipient, or re-sent under another sessionId, fails to decrypt.
    /// Format must match the Java client byte for byte: UTF-8 of "from\nto".
    /// </summary>
    private static byte[] AssociatedData(string fromSessionId, string toSessionId) =>
        Encoding.UTF8.GetBytes($"{fromSessionId}\n{toSessionId}");

    // "D" = the lowercase 8-4-4-4-12 form, the same one the sessionId has on the wire.
    private static byte[] AssociatedData(Guid fromSessionId, Guid toSessionId) =>
        AssociatedData(fromSessionId.ToString("D"), toSessionId.ToString("D"));

    public string Encrypt(string text, Guid fromSessionId, Guid toSessionId)
    {
        var plain = Encoding.UTF8.GetBytes(text);
        var blob = new byte[NonceSize + plain.Length + TagSize];
        var nonce = blob.AsSpan(0, NonceSize);
        RandomNumberGenerator.Fill(nonce); // fresh nonce per message – never reuse one with the same key

        using var aes = new AesGcm(key, TagSize);
        aes.Encrypt(nonce, plain, blob.AsSpan(NonceSize, plain.Length), blob.AsSpan(NonceSize + plain.Length, TagSize),
            AssociatedData(fromSessionId, toSessionId));
        return Convert.ToBase64String(blob);
    }

    /// <returns>
    /// false if the text isn't ours to decrypt: not base64, too short, wrong key, tampered with,
    /// or not sent from <paramref name="fromSessionId"/> to <paramref name="toSessionId"/>.
    /// </returns>
    public bool TryDecrypt(string encoded, Guid fromSessionId, Guid toSessionId, [NotNullWhen(true)] out string? text)
    {
        text = null;

        var blob = new byte[encoded.Length * 3 / 4];
        if (!Convert.TryFromBase64String(encoded, blob, out var length) || length < NonceSize + TagSize)
            return false;

        var cipherLength = length - NonceSize - TagSize;
        var plain = new byte[cipherLength];
        try
        {
            using var aes = new AesGcm(key, TagSize);
            aes.Decrypt(blob.AsSpan(0, NonceSize), blob.AsSpan(NonceSize, cipherLength),
                blob.AsSpan(NonceSize + cipherLength, TagSize), plain, AssociatedData(fromSessionId, toSessionId));
        }
        catch (AuthenticationTagMismatchException)
        {
            return false;
        }

        text = Encoding.UTF8.GetString(plain);
        return true;
    }
}