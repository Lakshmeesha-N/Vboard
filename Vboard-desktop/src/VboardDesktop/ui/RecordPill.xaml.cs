using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Threading;

namespace VboardDesktop.Ui;

/// <summary>Recording pill. Sits where the bubble was: X, live wave, check.
/// Also carries sending, short notes and Retry (10s max) in the same spot.</summary>
public partial class RecordPill : Window
{
    private readonly List<List<Border>> _cols = new();
    private readonly List<float> _history = new();
    private readonly DispatcherTimer _noteTimer;
    private readonly DispatcherTimer _retryTimer;
    private readonly DispatcherTimer _busyDelayTimer;

    public event Action? DoneClicked;
    public event Action? CancelClicked;
    public event Action? RetryClicked;
    public event Action? NoteDone;
    public event Action? RetryExpired;

    public RecordPill()
    {
        InitializeComponent();
        Width = Config.BubbleConfig.PillWidth;
        Height = Config.BubbleConfig.PillHeight;
        PillBox.CornerRadius = new CornerRadius(Config.BubbleConfig.PillRadius);
        PillBox.Padding = new Thickness(
            Config.BubbleConfig.PillPadH, Config.BubbleConfig.PillPadV,
            Config.BubbleConfig.PillPadH, Config.BubbleConfig.PillPadV);
        CancelButton.Margin = new Thickness(Config.BubbleConfig.PillWaveGap, 0, 0, 0);
        DoneButton.Margin = new Thickness(Config.BubbleConfig.PillBtnGap, 0, 0, 0);
        var dotBrush = new System.Windows.Media.SolidColorBrush(
            (System.Windows.Media.Color)System.Windows.Media.ColorConverter.ConvertFromString(Config.BubbleConfig.PillDot));
        for (int c = 0; c < Config.BubbleConfig.PillCols; c++)
        {
            var column = new StackPanel
            {
                Orientation = System.Windows.Controls.Orientation.Vertical,
                VerticalAlignment = VerticalAlignment.Center,
                HorizontalAlignment = System.Windows.HorizontalAlignment.Center,
                Height = Config.BubbleConfig.PillRows * Config.BubbleConfig.PillDotSize
                    + Config.BubbleConfig.PillRows * Config.BubbleConfig.PillDotGap,
                Margin = new Thickness(Config.BubbleConfig.PillColGap / 2, 0, Config.BubbleConfig.PillColGap / 2, 0),
            };
            var dots = new List<Border>();
            for (int r = 0; r < Config.BubbleConfig.PillRows; r++)
            {
                var dot = new Border
                {
                    Width = Config.BubbleConfig.PillDotSize,
                    Height = Config.BubbleConfig.PillDotSize,
                    Background = dotBrush,
                    CornerRadius = new CornerRadius(Config.BubbleConfig.PillDotSize / 2),
                    Margin = new Thickness(0, Config.BubbleConfig.PillDotGap / 2, 0, Config.BubbleConfig.PillDotGap / 2),
                    VerticalAlignment = VerticalAlignment.Center,
                    HorizontalAlignment = System.Windows.HorizontalAlignment.Center,
                    Opacity = 0,
                };
                dots.Add(dot);
                column.Children.Add(dot);
            }

            _cols.Add(dots);
            BarsPanel.Children.Add(column);
        }

        CancelButton.Click += (_, _) => CancelClicked?.Invoke();
        DoneButton.Click += (_, _) => DoneClicked?.Invoke();
        RetryButton.Click += (_, _) =>
        {
            _retryTimer.Stop();
            RetryClicked?.Invoke();
        };
        _noteTimer = new DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(Config.BubbleConfig.NoteTimeoutMs),
        };
        _noteTimer.Tick += (_, _) =>
        {
            _noteTimer.Stop();
            NoteDone?.Invoke();
        };
        _retryTimer = new DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(Config.BubbleConfig.RetryTimeoutMs),
        };
        _retryTimer.Tick += (_, _) =>
        {
            _retryTimer.Stop();
            RetryExpired?.Invoke();
        };
        _busyDelayTimer = new DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(Config.BubbleConfig.BusyDelayMs),
        };
        _busyDelayTimer.Tick += (_, _) =>
        {
            _busyDelayTimer.Stop();
            ShowBusy();
        };
    }

    public void ShowRecording()
    {
        StopTimers();
        StopBoard();
        NoteText.Visibility = Visibility.Collapsed;
        RetryButton.Visibility = Visibility.Collapsed;
        Spinner.Visibility = Visibility.Collapsed;
        RecordPanel.Visibility = Visibility.Visible;
        CancelButton.Visibility = Visibility.Visible;
        DoneButton.Visibility = Visibility.Visible;
        CancelButton.IsEnabled = true;
        DoneButton.IsEnabled = true;
        BarsPanel.Visibility = Visibility.Visible;
        LeftCell.Width = Config.BubbleConfig.PillWaveWidth;
        Width = Config.BubbleConfig.PillWidth;
        PillBox.Background = new System.Windows.Media.SolidColorBrush(
            (System.Windows.Media.Color)System.Windows.Media.ColorConverter.ConvertFromString(Config.BubbleConfig.PillBackground));
        PillBox.BorderThickness = new Thickness(1);
        _history.Clear();
        for (int c = 0; c < Config.BubbleConfig.PillCols; c++)
        {
            _history.Add(0);
        }

        RenderWave();
    }

    public void ShowBusy()
    {
        StopTimers();
        NoteText.Visibility = Visibility.Collapsed;
        RetryButton.Visibility = Visibility.Collapsed;
        RecordPanel.Visibility = Visibility.Visible;
        CancelButton.Visibility = Visibility.Visible;
        DoneButton.Visibility = Visibility.Visible;
        CancelButton.IsEnabled = false;
        DoneButton.IsEnabled = false;
        BarsPanel.Visibility = Visibility.Collapsed;
        LeftCell.Width = Config.BubbleConfig.PillWaveWidth;
        Spinner.Visibility = Visibility.Visible;
        Width = Config.BubbleConfig.PillWidth;
        PillBox.Background = new System.Windows.Media.SolidColorBrush(
            (System.Windows.Media.Color)System.Windows.Media.ColorConverter.ConvertFromString(Config.BubbleConfig.PillBackground));
        PillBox.BorderThickness = new Thickness(1);
        StartBoard();
    }

    public void ShowNote(string text)
    {
        StopTimers();
        StopBoard();
        Spinner.Visibility = Visibility.Collapsed;
        BarsPanel.Visibility = Visibility.Collapsed;
        RetryButton.Visibility = Visibility.Collapsed;
        RecordPanel.Visibility = Visibility.Visible;
        CancelButton.Visibility = Visibility.Visible;
        DoneButton.Visibility = Visibility.Visible;
        CancelButton.IsEnabled = false;
        DoneButton.IsEnabled = false;
        NoteText.Text = text;
        NoteText.Visibility = Visibility.Visible;
        LeftCell.Width = Config.BubbleConfig.NoteWidth
            - (2 * Config.BubbleConfig.PillPadH)
            - Config.BubbleConfig.PillWaveGap
            - Config.BubbleConfig.PillButton
            - Config.BubbleConfig.PillBtnGap
            - Config.BubbleConfig.PillButton;
        Width = Config.BubbleConfig.NoteWidth;
        PillBox.Background = new System.Windows.Media.SolidColorBrush(
            (System.Windows.Media.Color)System.Windows.Media.ColorConverter.ConvertFromString(Config.BubbleConfig.PillGhostBg));
        PillBox.BorderThickness = new Thickness(0);
        _noteTimer.Start();
    }

    public void ShowRetry(string text)
    {
        StopTimers();
        StopBoard();
        Spinner.Visibility = Visibility.Collapsed;
        RecordPanel.Visibility = Visibility.Collapsed;
        NoteText.Visibility = Visibility.Collapsed;
        RetryButton.Content = text;
        RetryButton.Visibility = Visibility.Visible;
        Width = Config.BubbleConfig.NoteWidth;
        PillBox.Background = new System.Windows.Media.SolidColorBrush(
            (System.Windows.Media.Color)System.Windows.Media.ColorConverter.ConvertFromString(Config.BubbleConfig.PillGhostBg));
        PillBox.BorderThickness = new Thickness(0);
        _retryTimer.Start();
    }

    public void SetLoudness(float level)
    {
        if (RecordPanel.Visibility != Visibility.Visible)
        {
            return;
        }

        if (!CancelButton.IsEnabled)
        {
            return;
        }

        float smooth = level;
        if (_history.Count > 0)
        {
            smooth = _history[^1] * 0.5f + level * 0.5f;
        }

        while (_history.Count >= Config.BubbleConfig.PillCols)
        {
            _history.RemoveAt(0);
        }

        _history.Add(smooth);
        RenderWave();
    }

    protected override void OnSourceInitialized(EventArgs e)
    {
        base.OnSourceInitialized(e);
        var handle = new WindowInteropHelper(this).Handle;
        if (handle == IntPtr.Zero)
        {
            return;
        }

        nint style = GetWindowLongPtr(handle, Config.BubbleConfig.GwlExStyle);
        SetWindowLongPtr(handle, Config.BubbleConfig.GwlExStyle, style | Config.BubbleConfig.WsExNoActivate);

        var source = HwndSource.FromHwnd(handle);
        source?.AddHook(WndProc);
    }

    private void StopTimers()
    {
        _noteTimer.Stop();
        _retryTimer.Stop();
        _busyDelayTimer.Stop();
    }

    public void StartBusyDelay()
    {
        StopTimers();
        StopBoard();
        _busyDelayTimer.Start();
    }

    public void StopAll()
    {
        StopTimers();
        StopBoard();
    }

    private void RenderWave()
    {
        double mid = (Config.BubbleConfig.PillRows - 1) / 2.0;
        for (int c = 0; c < _cols.Count && c < _history.Count; c++)
        {
            float h = _history[c];
            if (h < 0)
            {
                h = 0;
            }

            if (h > 1)
            {
                h = 1;
            }

            double eff = Math.Min(1, h * 1.6);
            int count = Math.Max(1, (int)Math.Round(Config.BubbleConfig.PillRows * (0.15 + 0.85 * eff)));
            double brightness = 0.35 + 0.6 * eff;
            for (int r = 0; r < _cols[c].Count; r++)
            {
                double dist = Math.Abs(r - mid);
                _cols[c][r].Opacity = dist * 2 < count ? brightness : 0;
            }
        }
    }

    private void StartBoard()
    {
        try
        {
            ((System.Windows.Media.Animation.Storyboard)FindResource("BusySpin")).Begin(this, true);
        }
        catch
        {
        }
    }

    private void StopBoard()
    {
        try
        {
            ((System.Windows.Media.Animation.Storyboard)FindResource("BusySpin")).Stop(this);
        }
        catch
        {
        }
    }

    private IntPtr WndProc(IntPtr hwnd, int msg, IntPtr wParam, IntPtr lParam, ref bool handled)
    {
        if (msg == Config.BubbleConfig.WmMouseActivate)
        {
            handled = true;
            return new IntPtr(Config.BubbleConfig.MaNoActivate);
        }

        return IntPtr.Zero;
    }

    [DllImport("user32.dll", EntryPoint = "GetWindowLongPtrW")]
    private static extern nint GetWindowLongPtr(IntPtr hWnd, int nIndex);

    [DllImport("user32.dll", EntryPoint = "SetWindowLongPtrW")]
    private static extern nint SetWindowLongPtr(IntPtr hWnd, int nIndex, nint dwNewLong);
}
