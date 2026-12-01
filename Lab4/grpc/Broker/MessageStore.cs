using System.Collections.Concurrent;
using System.Text.RegularExpressions;
using System.Threading.Channels;
using Broker.Grpc;
using Google.Protobuf;
using Google.Protobuf.WellKnownTypes;

namespace Broker;

// All topics and their messages. Each topic has its own lock: while one publish
// holds it, it gives the next id, saves the topic and puts the message in the
// queue, so ids never repeat and the queue order is the id order.
//
// On disk (Task 2): one file per topic, data/<topic>.jsonl, one message per line.
public partial class MessageStore(Channel<Message> queue)
{
    public const string DataDir = "data";

    private class Topic
    {
        public long NextId = 1;
        public readonly List<Message> Messages = [];
    }

    private readonly ConcurrentDictionary<string, Topic> _topics = Load();

    // a topic is also a file name, so only safe characters
    [GeneratedRegex("^[A-Za-z0-9_-]{1,64}$")]
    private static partial Regex TopicName();

    public static bool IsValidTopic(string topic) => TopicName().IsMatch(topic);

    public Message Append(string topic, string sender, string body)
    {
        var t = _topics.GetOrAdd(topic, _ => new Topic());
        lock (t)
        {
            var message = new Message
            {
                Id = t.NextId,
                Topic = topic,
                Sender = sender,
                Body = body,
                Time = Timestamp.FromDateTime(DateTime.UtcNow),
            };
            t.Messages.Add(message);
            try
            {
                Save(topic, t.Messages);
            }
            catch
            {
                t.Messages.RemoveAt(t.Messages.Count - 1); // not on disk: as if it never came
                throw;
            }
            t.NextId++;
            queue.Writer.TryWrite(message); // unbounded queue: always succeeds
            return message;
        }
    }

    public List<TopicInfo> List()
    {
        var result = new List<TopicInfo>();
        foreach (var (name, t) in _topics)
            lock (t)
                result.Add(new TopicInfo { Name = name, Count = t.Messages.Count });
        return result.OrderBy(i => i.Name).ToList();
    }

    // Write the whole topic to a temporary file, then put it in the place of the old one.
    // The rename is atomic: a broker killed at any moment leaves the old file or the new one.
    private static void Save(string topic, List<Message> messages)
    {
        var path = Path.Combine(DataDir, topic + ".jsonl");
        var tmp = path + ".tmp";
        using (var file = new FileStream(tmp, FileMode.Create, FileAccess.Write))
        using (var writer = new StreamWriter(file))
        {
            foreach (var m in messages)
                writer.WriteLine(JsonFormatter.Default.Format(m));
            writer.Flush();
            file.Flush(flushToDisk: true);
        }
        File.Move(tmp, path, overwrite: true);
    }

    // At start: read every topic file back; the ids go on from the last one.
    // Leftover .tmp files (a broker killed mid-write) are ignored.
    private static ConcurrentDictionary<string, Topic> Load()
    {
        Directory.CreateDirectory(DataDir);
        var topics = new ConcurrentDictionary<string, Topic>();
        foreach (var path in Directory.GetFiles(DataDir, "*.jsonl"))
        {
            var name = Path.GetFileNameWithoutExtension(path);
            var t = new Topic();
            foreach (var line in File.ReadLines(path).Where(l => l.Length > 0))
                t.Messages.Add(JsonParser.Default.Parse<Message>(line));
            t.NextId = t.Messages.Count == 0 ? 1 : t.Messages[^1].Id + 1;
            topics[name] = t;
            Log.Write("broker", "Load", name, (t.NextId - 1).ToString(), $"{t.Messages.Count} messages");
        }
        return topics;
    }
}
