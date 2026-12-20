using System.IO;
using System.Runtime.InteropServices;
using System.Text.Json;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Threading;
using NoraProxy.Windows.Core;

namespace NoraProxy.Windows;

public partial class MainWindow
{
    private const long MaximumPlacementFileLength = 4096;
    private const uint DefaultNearestMonitor = 2;
    private bool _windowPlacementReady;
    private bool _windowPlacementCaptureQueued;
    private nint _windowPlacementHandle;
    private WindowPlacementData? _lastNormalPlacement;

    private void InitializeWindowPlacement()
    {
        Loaded += (_, _) =>
        {
            if (_windowPlacementReady) return;
            _windowPlacementHandle = new WindowInteropHelper(this).Handle;
            RestoreSavedWindowPlacement();
            _windowPlacementReady = true;
            QueueWindowPlacementCapture();
        };
        LocationChanged += (_, _) => QueueWindowPlacementCapture();
        SizeChanged += (_, _) => QueueWindowPlacementCapture();
        StateChanged += (_, _) => QueueWindowPlacementCapture();

        // Snapshot while the window handle is live; persist only after a close that was not canceled.
        Closing += (_, _) => CaptureNormalWindowPlacement();
        Closed += (_, _) =>
        {
            _windowPlacementReady = false;
            if (_lastNormalPlacement is { } saved) WriteWindowPlacement(saved);
        };
    }

    private void QueueWindowPlacementCapture()
    {
        if (!_windowPlacementReady || _windowPlacementCaptureQueued) return;
        _windowPlacementCaptureQueued = true;
        // Observe the settled WPF and Win32 state, not the intermediate states of a DPI/F11 transition.
        _ = Dispatcher.BeginInvoke(DispatcherPriority.Background, new Action(() =>
        {
            _windowPlacementCaptureQueued = false;
            CaptureNormalWindowPlacement();
        }));
    }

    private void CaptureNormalWindowPlacement()
    {
        var handle = _windowPlacementHandle;
        if (!_windowPlacementReady || handle == 0 || _fullScreen || WindowState != WindowState.Normal ||
            PlacementNative.IsIconic(handle) || PlacementNative.IsZoomed(handle) ||
            !PlacementNative.GetWindowRect(handle, out var rect) ||
            PlacementNative.ReadMonitor(PlacementNative.MonitorFromWindow(handle, DefaultNearestMonitor)) is not { } display)
            return;

        int dpi = (int)PlacementNative.GetDpiForWindow(handle);
        var saved = new WindowPlacementData(WindowPlacementPolicy.SchemaVersion, display.Device,
            rect.Left - display.Work.X, rect.Top - display.Work.Y,
            rect.Right - rect.Left, rect.Bottom - rect.Top, dpi);
        if (WindowPlacementPolicy.IsValid(saved)) _lastNormalPlacement = saved;
    }

    private void RestoreSavedWindowPlacement()
    {
        var handle = _windowPlacementHandle;
        if (handle == 0 || ReadWindowPlacement() is not { } saved) return;
        var current = PlacementNative.ReadMonitor(PlacementNative.MonitorFromWindow(handle, DefaultNearestMonitor));
        var target = PlacementNative.FindMonitor(saved.Monitor) ?? current;
        if (target is null) return;

        var firstDpi = (int)PlacementNative.GetDpiForWindow(handle);
        if (!WindowPlacementPolicy.TryRestore(saved, target.Work, firstDpi, MinWidth, MinHeight, out var initial) ||
            !PlacementNative.MoveWindow(handle, initial)) return;

        // Win32 reports the correct effective DPI after the HWND moves. Never mix WPF DIPs
        // from the old monitor with screen-pixel coordinates on the new monitor.
        var settledDpi = (int)PlacementNative.GetDpiForWindow(handle);
        var settled = PlacementNative.ReadMonitor(PlacementNative.MonitorFromWindow(handle, DefaultNearestMonitor));
        if (settled is not null && (settledDpi != firstDpi || settled.Handle != target.Handle) &&
            WindowPlacementPolicy.TryRestore(saved, settled.Work, settledDpi, MinWidth, MinHeight, out var final))
            PlacementNative.MoveWindow(handle, final);
    }

    private static string? WindowPlacementPath()
    {
        string local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        return string.IsNullOrEmpty(local) ? null : Path.Combine(local, "NoraProxy", "window-placement.json");
    }

    private static WindowPlacementData? ReadWindowPlacement()
    {
        if (WindowPlacementPath() is not { } path) return null;
        try
        {
            using var input = File.OpenRead(path);
            if (input.Length is <= 0 or > MaximumPlacementFileLength) return null;
            var bytes = new byte[(int)input.Length];
            input.ReadExactly(bytes);
            // Do not continue reading an unexpectedly grown file.
            if (input.ReadByte() != -1) return null;
            var saved = JsonSerializer.Deserialize<WindowPlacementData>(bytes, new JsonSerializerOptions { MaxDepth = 8 });
            return WindowPlacementPolicy.IsValid(saved) ? saved : null;
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException or JsonException)
        {
            return null; // Optional geometry must never prevent startup.
        }
    }

    private static void WriteWindowPlacement(WindowPlacementData saved)
    {
        if (!WindowPlacementPolicy.IsValid(saved) || WindowPlacementPath() is not { } path) return;
        var temporary = path + ".tmp-" + Guid.NewGuid().ToString("N");
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            File.WriteAllBytes(temporary, JsonSerializer.SerializeToUtf8Bytes(saved));
            File.Move(temporary, path, overwrite: true);
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException)
        {
            // A read-only profile or failed write must never block closing.
        }
        finally
        {
            try { File.Delete(temporary); }
            catch (Exception error) when (error is IOException or UnauthorizedAccessException) { }
        }
    }

    private static class PlacementNative
    {
        [StructLayout(LayoutKind.Sequential)]
        internal struct Rect
        {
            internal int Left, Top, Right, Bottom;
        }

        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        private struct MonitorInfo
        {
            internal int Size;
            internal Rect Monitor;
            internal Rect Work;
            internal uint Flags;
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)]
            internal string Device;
        }

        internal sealed record Display(nint Handle, string Device, WindowPlacementBounds Work);

        [UnmanagedFunctionPointer(CallingConvention.Winapi)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private delegate bool MonitorCallback(nint monitor, nint hdc, nint rectangle, nint state);

        [DllImport("user32.dll")]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool EnumDisplayMonitors(nint hdc, nint clip, MonitorCallback callback, nint state);

        [DllImport("user32.dll", EntryPoint = "GetMonitorInfoW", CharSet = CharSet.Unicode, ExactSpelling = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool GetMonitorInfo(nint monitor, ref MonitorInfo info);

        [DllImport("user32.dll")]
        internal static extern nint MonitorFromWindow(nint hwnd, uint flags);

        [DllImport("user32.dll")]
        internal static extern uint GetDpiForWindow(nint hwnd);

        [DllImport("user32.dll")]
        [return: MarshalAs(UnmanagedType.Bool)]
        internal static extern bool IsIconic(nint hwnd);

        [DllImport("user32.dll")]
        [return: MarshalAs(UnmanagedType.Bool)]
        internal static extern bool IsZoomed(nint hwnd);

        [DllImport("user32.dll")]
        [return: MarshalAs(UnmanagedType.Bool)]
        internal static extern bool GetWindowRect(nint hwnd, out Rect bounds);

        [DllImport("user32.dll")]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool SetWindowPos(nint hwnd, nint after, int x, int y, int width, int height, uint flags);

        internal static Display? ReadMonitor(nint handle)
        {
            var info = new MonitorInfo { Size = Marshal.SizeOf<MonitorInfo>(), Device = string.Empty };
            if (handle == 0 || !GetMonitorInfo(handle, ref info) || string.IsNullOrEmpty(info.Device)) return null;
            return new(handle, info.Device, new(info.Work.Left, info.Work.Top,
                info.Work.Right - info.Work.Left, info.Work.Bottom - info.Work.Top));
        }

        internal static Display? FindMonitor(string device)
        {
            Display? match = null;
            EnumDisplayMonitors(0, 0, (monitor, _, _, _) =>
            {
                var display = ReadMonitor(monitor);
                if (display is null || !string.Equals(display.Device, device, StringComparison.OrdinalIgnoreCase))
                    return true;
                match = display;
                return false;
            }, 0);
            return match;
        }

        internal static bool MoveWindow(nint hwnd, WindowPlacementBounds bounds) =>
            SetWindowPos(hwnd, 0, bounds.X, bounds.Y, bounds.Width, bounds.Height,
                0x0004 | 0x0010); // SWP_NOZORDER | SWP_NOACTIVATE.
    }
}
