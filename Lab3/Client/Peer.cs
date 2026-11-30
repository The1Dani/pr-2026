using System.Net;
using System.Net.Sockets;

public class Peer
{
    public string Name { get; }
    public Guid Id { get; }
    public IPEndPoint EndPoint { get; private set; }
    public DateTime LastSeen { get; private set; } = DateTime.UtcNow;

    public Peer(string name, Guid id, IPEndPoint endPoint)
    {
        Name = name;
        Id = id;
        EndPoint = endPoint;
    }

    public static Peer New(string name, IPEndPoint endPoint) => new(name, Guid.NewGuid(), endPoint);

    public void Touch(IPEndPoint endPoint)
    {
        EndPoint = endPoint;
        LastSeen = DateTime.UtcNow;
    }

    public async Task WriteAsync(byte[] data, CancellationToken ct = default)
    {
        try
        {
            await Listener.Instance.SendAsync(data, EndPoint, ct);
        }
        catch (SocketException e)
        {
            Terminal.Instance.Error($"could not reach {Name}: {e.Message}");
        }
    }

    public override string ToString() => $"{Name} ({EndPoint.Address})";
}
