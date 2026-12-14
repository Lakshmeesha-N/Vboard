using System;
using System.Windows.Forms;
using VboardDesktop.Config;

namespace VboardDesktop.Ui;

/// <summary>Tray icon only. Views only, no backend calls.</summary>
internal sealed class TrayIcon : IDisposable
{
    private readonly NotifyIcon _icon;
    private bool _disposed;

    public event Action? SettingsClicked;
    public event Action? SignOutClicked;
    public event Action? TestClicked;
    public event Action? QuitClicked;

    public TrayIcon()
    {
        _icon = new NotifyIcon
        {
            Text = "Vboard",
            Icon = System.Drawing.SystemIcons.Application,
            Visible = true,
        };

        var menu = new ContextMenuStrip();
        menu.Items.Add("Settings", null, (_, _) => SettingsClicked?.Invoke());
        menu.Items.Add("Sign out", null, (_, _) => SignOutClicked?.Invoke());
        menu.Items.Add("Test popup", null, (_, _) => TestClicked?.Invoke());
        menu.Items.Add("Quit", null, (_, _) => QuitClicked?.Invoke());
        _icon.ContextMenuStrip = menu;
    }

    public void ShowNote(string text)
    {
        try
        {
            _icon.ShowBalloonTip(AppConfig.BalloonTimeoutMs, AppConfig.TrayTitle, text, ToolTipIcon.None);
        }
        catch
        {
        }
    }

    public void Dispose()
    {
        if (_disposed)
        {
            return;
        }

        _disposed = true;
        _icon.Visible = false;
        _icon.Dispose();
    }
}
