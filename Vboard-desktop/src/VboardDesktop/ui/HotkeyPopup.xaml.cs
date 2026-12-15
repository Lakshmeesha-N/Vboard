using System;
using System.Collections.Generic;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Threading;

namespace VboardDesktop.Ui;

/// <summary>Short black pill. Bars wave while on, words are short notes. Views only.</summary>
public partial class HotkeyPopup : System.Windows.Window
{
    private readonly DispatcherTimer _hideTimer;
    private readonly DispatcherTimer _waveTimer;
    private readonly List<Border> _bars = new();
    private double _phase;
    private double _energy;
    private bool _retryArmed;

    public event Action? RetryClicked;

    public HotkeyPopup()
    {
        InitializeComponent();
        MouseLeftButtonUp += (_, _) =>
        {
            if (_retryArmed)
            {
                RetryClicked?.Invoke();
            }
        };
        for (int i = 0; i < Config.AppConfig.WaveBars; i++)
        {
            var bar = new Border
            {
                Width = Config.AppConfig.WaveBarWidth,
                Height = Config.AppConfig.WaveMinH,
                Background = System.Windows.Media.Brushes.White,
                CornerRadius = new CornerRadius(Config.AppConfig.WaveBarWidth / 2),
                Margin = new Thickness(Config.AppConfig.WaveBarGap, 0, Config.AppConfig.WaveBarGap, 0),
                VerticalAlignment = VerticalAlignment.Center,
            };
            _bars.Add(bar);
            BarsPanel.Children.Add(bar);
        }

        _hideTimer = new DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(Config.AppConfig.BalloonTimeoutMs),
        };
        _hideTimer.Tick += (_, _) =>
        {
            _hideTimer.Stop();
            Hide();
        };
        _waveTimer = new DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(Config.AppConfig.WaveIntervalMs),
        };
        _waveTimer.Tick += (_, _) =>
        {
            _phase += 0.55;
            _energy += 0.08;
            double loud = System.Math.Pow(System.Math.Max(0, System.Math.Sin(_energy)), 2.0);
            double calm = 0.12 + 0.88 * loud;
            double min = Config.AppConfig.WaveMinH;
            double span = Config.AppConfig.WaveMaxH - min;
            for (int i = 0; i < _bars.Count; i++)
            {
                double wave = System.Math.Abs(System.Math.Sin(_phase + i * 0.5));
                _bars[i].Height = min + span * wave * calm;
            }
        };
    }

    public void ShowText(string text)
    {
        _retryArmed = false;
        _waveTimer.Stop();
        _hideTimer.Stop();
        BarsPanel.Visibility = Visibility.Collapsed;
        NoteText.Visibility = Visibility.Visible;
        NoteText.Text = text;
        PlaceBottomCenter();
        Show();
        Activate();
        _hideTimer.Start();
    }

    public void ShowRecording()
    {
        _retryArmed = false;
        _hideTimer.Stop();
        _waveTimer.Stop();
        NoteText.Visibility = Visibility.Collapsed;
        BarsPanel.Visibility = Visibility.Visible;
        foreach (var bar in _bars)
        {
            bar.Height = Config.AppConfig.WaveMinH;
        }

        _phase = 0;
        _energy = 0;
        PlaceBottomCenter();
        Show();
        Activate();
    }

    public void ShowRetry()
    {
        _waveTimer.Stop();
        _hideTimer.Stop();
        BarsPanel.Visibility = Visibility.Collapsed;
        NoteText.Visibility = Visibility.Visible;
        NoteText.Text = Config.AppConfig.RetryNote;
        _retryArmed = true;
        PlaceBottomCenter();
        Show();
        Activate();
    }

    public void HideRecording()
    {
        _retryArmed = false;
        _waveTimer.Stop();
        Hide();
        BarsPanel.Visibility = Visibility.Collapsed;
        NoteText.Visibility = Visibility.Visible;
    }

    public void SetLoudness(float level)
    {
        if (BarsPanel.Visibility != Visibility.Visible)
        {
            return;
        }

        if (level < 0)
        {
            level = 0;
        }

        if (level > 1)
        {
            level = 1;
        }

        _phase += 0.55;
        double min = Config.AppConfig.WaveMinH;
        double span = Config.AppConfig.WaveMaxH - min;
        for (int i = 0; i < _bars.Count; i++)
        {
            double wave = System.Math.Abs(System.Math.Sin(_phase + i * 0.5));
            _bars[i].Height = min + span * level * wave;
        }
    }

    private void PlaceBottomCenter()
    {
        Show();
        UpdateLayout();
        var area = System.Windows.SystemParameters.WorkArea;
        Left = area.Left + (area.Width - ActualWidth) / 2;
        Top = area.Bottom - ActualHeight - Config.AppConfig.PopupGapAboveTaskbarPx;
    }
}
