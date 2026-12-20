using System.Net.NetworkInformation;

namespace NoraProxy.Windows.Core;

internal sealed class WindowsTunnelRate
{
    internal readonly record struct Sample(string Adapter, long Received, long Sent, long Tick);
    internal readonly record struct Rate(double Down, double Up);
    private Sample? _previous;
    private readonly Queue<Rate> _history = new();
    internal IReadOnlyCollection<Rate> History => _history;
    internal const int Capacity = 40;

    internal static Sample? Read()
    {
        try
        {
            var nic = NetworkInterface.GetAllNetworkInterfaces().FirstOrDefault(n =>
                n.OperationalStatus == OperationalStatus.Up && string.Equals(n.Name, "NoraProxy", StringComparison.OrdinalIgnoreCase));
            if (nic == null) return null;
            var counters = nic.GetIPStatistics();
            return new(nic.Id, counters.BytesReceived, counters.BytesSent, Environment.TickCount64);
        }
        catch (Exception ex) when (ex is NetworkInformationException or PlatformNotSupportedException or InvalidOperationException)
        {
            return null;
        }
    }

    internal Rate? Add(Sample? sample)
    {
        var old = _previous;
        _previous = sample;
        if (sample is not { } now || old is not { } last || last.Adapter != now.Adapter ||
            now.Received < last.Received || now.Sent < last.Sent || now.Tick - last.Tick is <= 0 or > 5000)
        {
            _history.Clear();
            return null;
        }
        var seconds = (now.Tick - last.Tick) / 1000d;
        var rate = new Rate((now.Received - last.Received) / seconds, (now.Sent - last.Sent) / seconds);
        _history.Enqueue(rate);
        if (_history.Count > Capacity) _history.Dequeue();
        return rate;
    }
}
