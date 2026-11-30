using System.Text;
using System.Threading.Channels;

/// <summary>
/// Single owner of the console. Prints formatted lines from any thread while keeping the
/// user's half-typed input intact: every write erases the input line, prints, then redraws it.
/// </summary>
public sealed class Terminal
{
    private static readonly Lazy<Terminal> _instance = new(() => new Terminal());
    public static Terminal Instance => _instance.Value;

    private const string Prompt = "> ";

    private readonly Lock _lock = new();
    private readonly StringBuilder _input = new();
    private readonly Channel<string> _lines =
        Channel.CreateUnbounded<string>(new UnboundedChannelOptions { SingleReader = true, SingleWriter = true });

    // When stdin/stdout are piped (tests, scripts) there's no cursor to manage.
    private readonly bool _interactive = !Console.IsInputRedirected && !Console.IsOutputRedirected;
    private Thread? _reader;

    private Terminal() { }

    /// <summary>When false, <see cref="Debug"/> prints nothing.</summary>
    public bool DebugEnabled { get; set; }

    // ───────────── output ─────────────

    /// <summary>
    /// Debug lines go to stderr, so `2&gt;debug.log` separates them from the chat.
    /// Colour is an inline ANSI code (Console.ForegroundColor would write its escape to stdout).
    /// </summary>
    public void Debug(string text)
    {
        if (!DebugEnabled) return;

        lock (_lock)
        {
            ClearInputLine();
            var line = $"[{DateTime.Now:HH:mm:ss}] # {text}";
            Console.Error.WriteLine(Console.IsErrorRedirected ? line : $"\x1b[33m{line}\x1b[0m");
            DrawInputLine();
        }
    }

    public void Info(string text) => Write(ConsoleColor.DarkGray, $"* {text}");
    public void Error(string text) => Write(ConsoleColor.Red, $"! {text}");
    public void Chat(string name, string text, bool own = false) =>
        Write(own ? ConsoleColor.Green : ConsoleColor.Cyan, name, text);
    /// <summary>A direct message, e.g. "Ana → Bob: hi" (sent) or "Bob → you: hi" (received).</summary>
    public void Direct(string from, string to, string text) =>
        Write(ConsoleColor.Magenta, $"{from} → {to}", text);

    private void Write(ConsoleColor color, string head, string? body = null)
    {
        lock (_lock)
        {
            ClearInputLine();
            Console.ForegroundColor = ConsoleColor.DarkGray;
            Console.Write($"[{DateTime.Now:HH:mm:ss}] ");
            Console.ForegroundColor = color;
            Console.Write(head);
            Console.ResetColor();
            Console.WriteLine(body is null ? "" : $": {body}");
            DrawInputLine();
        }
    }

    // ───────────── input ─────────────

    /// <summary>Lines the user submitted (trimmed, non-empty, ≤ Packet.MaxTextLength chars).</summary>
    public IAsyncEnumerable<string> ReadLinesAsync(CancellationToken ct)
    {
        lock (_lock)
        {
            if (_reader is null)
            {
                _reader = new Thread(_interactive ? ReadKeys : ReadRedirected)
                {
                    IsBackground = true,
                    Name = "terminal-input"
                };
                _reader.Start();
                DrawInputLine();
            }
        }

        return _lines.Reader.ReadAllAsync(ct);
    }

    private void ReadKeys()
    {
        while (true)
        {
            var key = Console.ReadKey(intercept: true);
            lock (_lock)
            {
                switch (key.Key)
                {
                    case ConsoleKey.Enter:
                        var line = _input.ToString().Trim();
                        ClearInputLine();
                        _input.Clear();
                        DrawInputLine();
                        if (line.Length > 0)
                            _lines.Writer.TryWrite(line);
                        break;

                    case ConsoleKey.Backspace:
                        if (_input.Length == 0) break;
                        ClearInputLine();
                        _input.Length--;
                        DrawInputLine();
                        break;

                    default:
                        if (char.IsControl(key.KeyChar)) break;
                        if (_input.Length >= Packet.MaxTextLength)
                        {
                            Console.Write('\a'); // limit reached – beep, ignore key
                            break;
                        }
                        _input.Append(key.KeyChar);
                        Console.Write(key.KeyChar);
                        break;
                }
            }
        }
    }

    private void ReadRedirected()
    {
        while (Console.In.ReadLine() is { } raw)
        {
            var line = raw.Trim();
            if (line.Length == 0) continue;
            if (line.Length > Packet.MaxTextLength)
            {
                Error($"message too long ({line.Length}/{Packet.MaxTextLength} chars), not sent");
                continue;
            }
            _lines.Writer.TryWrite(line);
        }
        _lines.Writer.TryComplete(); // EOF → input loop ends
    }

    // ───────────── cursor helpers (call under _lock) ─────────────

    private void ClearInputLine()
    {
        if (!_interactive || _reader is null) return;

        // The input may wrap over several rows; move up to its first row, then clear to end of screen.
        var width = Math.Max(1, Console.WindowWidth);
        var rows = (Prompt.Length + _input.Length - 1) / width;
        if (rows > 0) Console.Write($"\x1b[{rows}A");
        Console.Write("\r\x1b[J");
    }

    private void DrawInputLine()
    {
        if (!_interactive || _reader is null) return;
        Console.Write(Prompt);
        Console.Write(_input);
    }
}
