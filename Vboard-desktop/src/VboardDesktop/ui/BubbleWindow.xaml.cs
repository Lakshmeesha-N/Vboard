using System;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Interop;

namespace VboardDesktop.Ui;

/// <summary>Floating Voice / Clean up bubble. View only: no backend calls.
/// No-focus shell (Step 1): shows on top, never steals the typing cursor.
/// Wiring (click events, position memory) comes in later steps.</summary>
public partial class BubbleWindow : Window
{
    public BubbleWindow()
    {
        InitializeComponent();
        Width = Config.BubbleConfig.BubbleWidth;
        Height = Config.BubbleConfig.BubbleHeight;
        VoiceButton.ToolTip = Config.BubbleConfig.VoiceLabel;
        CleanupButton.ToolTip = Config.BubbleConfig.CleanupLabel;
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
