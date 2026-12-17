using System.IO;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;

namespace NoraProxy.Windows.Core;

/// <summary>Read-only shutdown evidence; not a DNS leak or WFP filter test.</summary>
internal static class WindowsDefaultRouteEvidence
{
    internal sealed record DefaultRoute(ushort Family, ulong Luid, string NextHop, uint Metric, uint Protocol);
    internal sealed record DnsOrder(string AdapterId, string OrderedResolvers);
    internal sealed record Snapshot(DefaultRoute[] Routes, DnsOrder[] Resolvers);

    private const ushort Unspecified = 0, Inet = 2, Inet6 = 23;

    // Windows SDK SOCKADDR_INET is a 28-byte union aligned to four bytes.
    // The overlap is intentional: bytes inside its IPv4/IPv6 address are read below.
    [StructLayout(LayoutKind.Explicit, Size = 28)]
    private struct SockaddrInet
    {
        [FieldOffset(0)] internal ushort Family;
        [FieldOffset(4)] internal uint V4;
        [FieldOffset(8)] internal uint V6A;
        [FieldOffset(12)] internal uint V6B;
        [FieldOffset(16)] internal uint V6C;
        [FieldOffset(20)] internal uint V6D;
        [FieldOffset(24)] internal uint ScopeId;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Prefix
    {
        internal SockaddrInet Address;
        internal byte Length;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct ForwardRow
    {
        internal ulong Luid;
        internal uint Index;
        internal Prefix Destination;
        internal SockaddrInet NextHop;
        internal byte SitePrefixLength;
        internal uint ValidLifetime, PreferredLifetime, Metric, Protocol;
        internal byte Loopback, AutoconfigureAddress, Publish, Immortal;
        internal uint Age, Origin;
    }

    // MIB_IPFORWARD_TABLE2 may have padding between its count and first row.
    [StructLayout(LayoutKind.Sequential)]
    private struct TableStart
    {
        internal uint Count;
        internal ForwardRow First;
    }

    internal static bool NativeLayoutIsSupported =>
        Marshal.SizeOf<SockaddrInet>() == 28 && Marshal.SizeOf<Prefix>() == 32 &&
        Marshal.SizeOf<ForwardRow>() == 104 &&
        Marshal.OffsetOf<ForwardRow>(nameof(ForwardRow.Destination)).ToInt32() == 12 &&
        Marshal.OffsetOf<ForwardRow>(nameof(ForwardRow.NextHop)).ToInt32() == 44 &&
        Marshal.OffsetOf<ForwardRow>(nameof(ForwardRow.Metric)).ToInt32() == 84 &&
        Marshal.OffsetOf<TableStart>(nameof(TableStart.First)).ToInt32() == 8;

    [DllImport("iphlpapi.dll", ExactSpelling = true)]
    private static extern uint GetIpForwardTable2(ushort family, out IntPtr table);

    [DllImport("iphlpapi.dll", ExactSpelling = true)]
    private static extern void FreeMibTable(IntPtr table);

    private static string NextHop(SockaddrInet address)
    {
        if (address.Family == Inet)
            return new IPAddress(BitConverter.GetBytes(address.V4)).ToString();
        if (address.Family == Inet6)
        {
            Span<byte> bytes = stackalloc byte[16];
            BitConverter.TryWriteBytes(bytes, address.V6A);
            BitConverter.TryWriteBytes(bytes[4..], address.V6B);
            BitConverter.TryWriteBytes(bytes[8..], address.V6C);
            BitConverter.TryWriteBytes(bytes[12..], address.V6D);
            return new IPAddress(bytes, address.ScopeId).ToString();
        }
        throw new IOException("Unknown default-route next-hop family.");
    }

    private static bool IsDefault(Prefix prefix) => prefix.Length == 0 && (prefix.Address.Family switch
    {
        Inet => prefix.Address.V4 == 0,
        Inet6 => (prefix.Address.V6A | prefix.Address.V6B | prefix.Address.V6C | prefix.Address.V6D) == 0,
        _ => false
    });

    internal static Snapshot Capture(string ownedAdapterName)
    {
        if (!OperatingSystem.IsWindows() || RuntimeInformation.ProcessArchitecture != Architecture.X64 || !NativeLayoutIsSupported)
            throw new PlatformNotSupportedException("Unsupported native routing table layout.");
        uint status = GetIpForwardTable2(Unspecified, out IntPtr table);
        if (status != 0 || table == IntPtr.Zero) throw new IOException("Windows routing snapshot unavailable.");
        List<DefaultRoute> routes = [];
        try
        {
            uint count = unchecked((uint)Marshal.ReadInt32(table));
            if (count > 65_536) throw new IOException("Windows routing snapshot exceeds expected limits.");
            int offset = Marshal.OffsetOf<TableStart>(nameof(TableStart.First)).ToInt32();
            int size = Marshal.SizeOf<ForwardRow>();
            for (int i = 0; i < count; i++)
            {
                var row = Marshal.PtrToStructure<ForwardRow>(IntPtr.Add(table, checked(offset + i * size)));
                if (IsDefault(row.Destination))
                    routes.Add(new(row.Destination.Address.Family, row.Luid, NextHop(row.NextHop), row.Metric, row.Protocol));
            }
        }
        finally { FreeMibTable(table); }

        var resolvers = NetworkInterface.GetAllNetworkInterfaces()
            .Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback &&
                !string.Equals(n.Name, ownedAdapterName, StringComparison.OrdinalIgnoreCase))
            .Select(n => new DnsOrder(n.Id, string.Join(",", n.GetIPProperties().DnsAddresses.Select(a => a.ToString()))))
            .ToArray();
        return new(routes.ToArray(), resolvers);
    }

    internal static bool Restored(Snapshot before, Snapshot after, bool ownedAdapterStillUp)
    {
        if (ownedAdapterStillUp || before.Routes.Length != after.Routes.Length ||
            before.Resolvers.Length != after.Resolvers.Length)
            return false;
        // Each snapshot must identify each underlay adapter exactly once.
        if (before.Resolvers.Select(r => r.AdapterId).Distinct(StringComparer.OrdinalIgnoreCase).Count() != before.Resolvers.Length ||
            after.Resolvers.Select(r => r.AdapterId).Distinct(StringComparer.OrdinalIgnoreCase).Count() != after.Resolvers.Length)
            return false;
        var afterCounts = after.Routes.GroupBy(r => r).ToDictionary(g => g.Key, g => g.Count());
        return before.Routes.GroupBy(r => r).All(g => afterCounts.TryGetValue(g.Key, out int count) && count == g.Count()) &&
            before.Resolvers.ToHashSet().SetEquals(after.Resolvers);
    }
}
