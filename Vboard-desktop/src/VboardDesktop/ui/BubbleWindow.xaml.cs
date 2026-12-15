using System;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;

namespace VboardDesktop.Ui;

/// <summary>Floating Voice / Clean up bubble. View only: no backend calls.
/// Voice is wired to ToggleVoice; cleanup wiring comes next.</summary>
public partial class BubbleWindow : Window
{
    private double _savedLeft;
    private double _savedTop;
    private System.Windows.Threading.DispatcherTimer? _noteTimer;

    public event Action? VoiceClicked;

    public BubbleWindow()
    {
        InitializeComponent();
        Width = Config.BubbleConfig.BubbleWidth;
        Height = Config.BubbleConfig.BubbleHeight;
        VoiceButton.ToolTip = Config.BubbleConfig.VoiceLabel;
        if (!BubbleSpot.TryLoad(Width, Height, out double left, out double top))
        {
            BubbleSpot.DefaultSpot(Width, Height, out left, out top);
        }

        Left = left;
        Top = top;
        _savedLeft = left;
        _savedTop = top;
        LocationChanged += (_, _) => SaveSpotIfMoved();
        _noteTimer = new System.Windows.Threading.DispatcherTimer
        {
            Interval = TimeSpan.FromMilliseconds(Config.BubbleConfig.NoteTimeoutMs),
        };
        _noteTimer.Tick += (_, _) => ShowIdle();
        VoiceButton.Click += (_, _) => VoiceClicked?.Invoke();
    }

    public void ShowIdle()
    {
        _noteTimer?.Stop();
        StopBoard("ListenPulse");
        VoiceButton.Opacity = 1;
        NoteText.Visibility = Visibility.Collapsed;
        ButtonsPanel.Visibility = Visibility.Visible;
        Width = Config.BubbleConfig.BubbleWidth;
    }

    public void ShowListening()
    {
        _noteTimer?.Stop();
        NoteText.Visibility = Visibility.Collapsed;
        ButtonsPanel.Visibility = Visibility.Visible;
        Width = Config.BubbleConfig.BubbleWidth;
        VoiceButton.Opacity = 1;
        StartBoard("ListenPulse");
    }

    public void ShowSending()
    {
        _noteTimer?.Stop();
        NoteText.Visibility = Visibility.Collapsed;
        ButtonsPanel.Visibility = Visibility.Visible;
        Width = Config.BubbleConfig.BubbleWidth;
        VoiceButton.Opacity = 1;
        StartBoard("ListenPulse");
    }

    public void ShowNote(string text)
    {
        _noteTimer?.Stop();
        StopBoard("ListenPulse");
        StopBoard("SendSpin");
        VoiceButton.Opacity = 1;
        ButtonsPanel.Visibility = Visibility.Collapsed;
        NoteText.Text = text;
        NoteText.Visibility = Visibility.Visible;
        Width = Config.BubbleConfig.NoteWidth;
        _noteTimer?.Start();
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

    private IntPtr WndProc(IntPtr hwnd, int msg, IntPtr wParam, IntPtr lParam, ref bool handled)
    {
        if (msg == Config.BubbleConfig.WmNCHitTest)
        {
            // Drag from anywhere except the buttons; the OS moves us, focus stays put.
            handled = true;
            return new IntPtr(IsOverButton() ? Config.BubbleConfig.HtClient : Config.BubbleConfig.HtCaption);
        }

        if (msg == Config.BubbleConfig.WmMouseActivate)
        {
            handled = true;
            return new IntPtr(Config.BubbleConfig.MaNoActivate);
        }

        return IntPtr.Zero;
    }

    private bool IsOverButton()
    {
        try
        {
            var mouse = System.Windows.Forms.Control.MousePosition;
            var hit = InputHitTest(PointFromScreen(new System.Windows.Point(mouse.X, mouse.Y))) as DependencyObject;
            while (hit != null)
            {
                if (hit is System.Windows.Controls.Button)
                {
                    return true;
                }

                hit = System.Windows.Media.VisualTreeHelper.GetParent(hit);
            }
        }
        catch
        {
        }

        return false;
    }

    private void SaveSpotIfMoved()
    {
        if (System.Math.Abs(Left - _savedLeft) < Config.BubbleConfig.SpotSaveGap
            && System.Math.Abs(Top - _savedTop) < Config.BubbleConfig.SpotSaveGap)
        {
            return;
        }

        _savedLeft = Left;
        _savedTop = Top;
        BubbleSpot.Save(Left, Top);
    }

    private void StartBoard(string key)
    {
        try
        {
            ((System.Windows.Media.Animation.Storyboard)FindResource(key)).Begin(this, true);
        }
        catch
        {
        }
    }

    private void StopBoard(string key)
    {
        try
        {
            ((System.Windows.Media.Animation.Storyboard)FindResource(key)).Stop(this);
        }
        catch
        {
        }
    }

    [DllImport("user32.dll", EntryPoint = "GetWindowLongPtrW")]
    private static extern nint GetWindowLongPtr(IntPtr hWnd, int nIndex);

    [DllImport("user32.dll", EntryPoint = "SetWindowLongPtrW")]
    private static extern nint SetWindowLongPtr(IntPtr hWnd, int nIndex, nint dwNewLong);
}
