using System;
using System.Windows;
using System.Windows.Media;

namespace VboardDesktop.Ui;

/// <summary>One-time hello: mic check, hotkey teach, try box. View plus a
/// level-only mic; words land here through the normal global flow.</summary>
public partial class SetupWindow : Window
{
    private Core.IRecorder? _mic;
    private bool _micHeard;
    private bool _hotkeySeen;

    public event Action? DoneClicked;

    public SetupWindow()
    {
        InitializeComponent();
        Loaded += (_, _) => StartMicCheck();
        Closed += (_, _) => StopMic();
        DoneButton.Click += (_, _) => DoneClicked?.Invoke();
    }

    public void MarkHotkey()
    {
        try
        {
            Dispatcher.BeginInvoke(() =>
            {
                if (_hotkeySeen)
                {
                    return;
                }

                _hotkeySeen = true;
                HotkeyTick.Text = "●";
                HotkeyTick.Foreground = new SolidColorBrush(System.Windows.Media.Color.FromRgb(0x6D, 0xFF, 0x8A));
                HotkeyText.Text = Config.AppConfig.SetupHotkeyDone;
            });
        }
        catch
        {
        }
    }

    private void StartMicCheck()
    {
        try
        {
            StopMic();
            var mic = new Core.NAudioRecorder();
            if (!mic.Start())
            {
                mic.Dispose();
                ShowNote(Config.AppConfig.MicFailed);
                return;
            }

            mic.Loudness += OnLoudness;
            _mic = mic;
        }
        catch
        {
            ShowNote(Config.AppConfig.MicFailed);
        }
    }

    private void OnLoudness(float level)
    {
        try
        {
            Dispatcher.BeginInvoke(() =>
            {
                try
                {
                    byte glow = (byte)Math.Min(255, 85 + level * 400);
                    MicDot.Fill = new SolidColorBrush(System.Windows.Media.Color.FromRgb(glow, 0x5C, 0xFF));
                    if (!_micHeard && level >= Config.AppConfig.SetupMicLevel)
                    {
                        _micHeard = true;
                        MicDot.Fill = new SolidColorBrush(System.Windows.Media.Color.FromRgb(0x6D, 0xFF, 0x8A));
                        MicText.Text = Config.AppConfig.SetupMicHeard;
                    }
                }
                catch
                {
                }
            });
        }
        catch
        {
        }
    }

    private void StopMic()
    {
        try
        {
            if (_mic != null)
            {
                _mic.Loudness -= OnLoudness;
                try
                {
                    _mic.Stop();
                }
                catch
                {
                }

                _mic.Dispose();
                _mic = null;
            }
        }
        catch
        {
        }
    }

    private void ShowNote(string text)
    {
        try
        {
            NoteText.Text = text;
            NoteText.Visibility = Visibility.Visible;
        }
        catch
        {
        }
    }
}
