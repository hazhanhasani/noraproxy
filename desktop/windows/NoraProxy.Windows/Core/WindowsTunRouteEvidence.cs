using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;

namespace NoraProxy.Windows.Core;

internal static class WindowsTunRouteEvidence
{
    /// <summary>
    /// Asks Windows which interface would carry this numeric destination; makes no network request.
    /// This is routing evidence, not evidence of successful tunnel traffic or DNS protection.
    /// </summary>
    internal static uint? BestInterface(IPAddress destination)
    {
        if (!OperatingSystem.IsWindows()) throw new PlatformNotSupportedException();
        if (destination.IsIPv4MappedToIPv6) destination = destination.MapToIPv4();
        if (destination.AddressFamily is not (AddressFamily.InterNetwork or AddressFamily.InterNetworkV6))
            throw new ArgumentException("Unsupported route family.", nameof(destination));
        var address = new IPEndPoint(destination, 0).Serialize();
        byte[] payload = address.Buffer.Span[..address.Size].ToArray();
        return GetBestInterfaceEx(payload, out uint best) == 0 && best != 0 ? best : null;
    }

    internal static uint? AdapterInterface(string adapterName, AddressFamily family)
    {
        var matches = NetworkInterface.GetAllNetworkInterfaces()
            .Where(i => string.Equals(i.Name, adapterName, StringComparison.OrdinalIgnoreCase))
            .ToArray();
        if (matches.Length != 1 || matches[0].OperationalStatus != OperationalStatus.Up) return null;
        try
        {
            var ip = matches[0].GetIPProperties();
            int? index = family switch
            {
                AddressFamily.InterNetwork => ip.GetIPv4Properties()?.Index,
                AddressFamily.InterNetworkV6 => ip.GetIPv6Properties()?.Index,
                _ => null
            };
            return index is > 0 ? (uint)index.Value : null;
        }
        catch (NetworkInformationException) { return null; }
    }

    [DllImport("iphlpapi.dll", ExactSpelling = true)]
    private static extern uint GetBestInterfaceEx([In] byte[] destinationAddress, out uint bestIfIndex);
}
