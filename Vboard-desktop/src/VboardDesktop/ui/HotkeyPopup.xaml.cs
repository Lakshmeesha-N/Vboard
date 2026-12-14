using System;
using System.Windows.Threading;

namespace VboardDesktop.Ui;

/// <summary>Whisper-style pill. Shows a short note, hides itself. Views only.</summary>
public partial class HotkeyPopup : System.Windows.Window
{
    private readonly DispatcherTimer _hideTimer;

    public HotkeyPopup()
    {
        InitializeComponent();
        _hideTimer = new DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(Config.AppConfig.BalloonTimeoutMs),
        };
        _hideTimer.Tick += (_, _) =>
        {
            _hideTimer.Stop();
            Hide();
        };
    }

    public void ShowText(string text)
    {
        NoteText.Text = text;
        _hideTimer.Stop();
        Show();
        UpdateLayout();
        var area = System.Windows.SystemParameters.WorkArea;
        Left = area.Left + (area.Width - ActualWidth) / 2;
        Top = area.Bottom - ActualHeight - Config.AppConfig.PopupGapAboveTaskbarPx;
        Activate();
        _hideTimer.Start();
    }
}
