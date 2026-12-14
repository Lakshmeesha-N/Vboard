using System;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace VboardDesktop.Core;

/// <summary>Global hotkey behind a small interface. Press toggles, nothing else.</summary>
internal interface IHotkey : IDisposable
{
    event Action? Pressed;

    bool Start();

    void Stop();
}

/// <summary>Ctrl+Alt+Space via RegisterHotKey. Hidden window only, no UI.</summary>
internal sealed class WindowsHotkey : NativeWindow, IHotkey
{
    private bool _started;
    private bool _disposed;

    public event Action? Pressed;

    public bool Start()
    {
        if (_started)
        {
            return true;
        }

        try
        {
            CreateHandle(new CreateParams());
        }
        catch
        {
            return false;
        }

        bool ok;
        try
        {
            ok = NativeMethods.RegisterHotKey(
                Handle,
                Config.AppConfig.HotkeyId,
                Config.AppConfig.HotkeyModifier,
                Config.AppConfig.HotkeyKey);
        }
        catch
        {
            ok = false;
        }

        if (!ok)
        {
            try
            {
                DestroyHandle();
            }
            catch
            {
            }

            return false;
        }

        _started = true;
        return true;
    }

    public void Stop()
    {
        if (!_started)
        {
            return;
        }

        _started = false;
        try
        {
            NativeMethods.UnregisterHotKey(Handle, Config.AppConfig.HotkeyId);
        }
        catch
        {
        }

        try
        {
            DestroyHandle();
        }
        catch
        {
        }
    }

    protected override void WndProc(ref Message m)
    {
        if (m.Msg == Config.AppConfig.WmHotkey)
        {
            Pressed?.Invoke();
        }

        base.WndProc(ref m);
    }

    public void Dispose()
    {
        if (_disposed)
        {
            return;
        }

        _disposed = true;
        Stop();
    }

    private static class NativeMethods
    {
        [DllImport("user32.dll", SetLastError = true)]
        internal static extern bool RegisterHotKey(IntPtr hWnd, int id, int fsModifiers, int vk);

        [DllImport("user32.dll", SetLastError = true)]
        internal static extern bool UnregisterHotKey(IntPtr hWnd, int id);
    }
}
