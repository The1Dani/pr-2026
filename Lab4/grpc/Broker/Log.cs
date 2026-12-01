namespace Broker;

// One line per request and per delivery: time | client | operation | topic | id | result.
// Printed to the console and appended to broker.log.
public static class Log
{
    private const string FilePath = "broker.log";
    private static readonly object Gate = new();

    public static void Write(string client, string op, string topic, string id, string result)
    {
        var line = $"{DateTime.Now:yyyy-MM-dd HH:mm:ss.fff} | {client} | {op} | {topic} | {id} | {result}";
        lock (Gate)
        {
            Console.WriteLine(line);
            File.AppendAllText(FilePath, line + Environment.NewLine);
        }
    }
}
