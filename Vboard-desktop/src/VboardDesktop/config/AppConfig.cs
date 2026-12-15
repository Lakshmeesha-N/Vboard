namespace VboardDesktop.Config;

/// <summary>All M1-1 defaults in one place. No URLs or messages in code.</summary>
internal static class AppConfig
{
    public const string BackendUrl = "http://127.0.0.1:8000";
    public const string HotkeyDefault = "Ctrl+Alt+J";
    public const string SettingsSoon = "Settings arrives in M6.";
    public const string NotSignedIn = "Not signed in yet.";
    public const string ListeningNote = "listening...";
    public const string StoppedNote = "stopped";
    public const string RunningNote = "Vboard running";
    public const string FirstTipText = "Press Ctrl+Alt+J to talk.";
    public const string TipFlagDir = "Vboard";
    public const string TipFlagFile = "tip_seen";
    public const string MicFailed = "Could not open microphone.";
    public const string TooShort = "Too short, try again.";
    public const string SendingNote = "sending...";
    public const string DidNotCatch = "Didn't catch that";
    public const string RetryNote = "Retry";
    public const string FailedNote = "Failed";
    public const string SendFailed = "Could not reach backend.";
    public const string TypeFailed = "Could not type that.";
    public const string LimitNote = "Limit reached, try later.";
    public const string TooLongNote = "Too long, try shorter.";
    public const int BackendTimeoutSec = 20;
    public const int StreamTimeoutSec = 65;
    public const int PasteWaitMs = 200;
    public const int ClipboardBackMs = 300;
    public const string HotkeyInUse = "Hotkey already in use.";
    public const string TrayTitle = "Vboard";
    public const int BalloonTimeoutMs = 2000;
    public const int HotkeyId = 1;
    public const int HotkeyModifier = 0x0001 | 0x0002;
    public const int HotkeyKey = 0x4A;
    public const int WmHotkey = 0x0312;
    public const int PopupGapAboveTaskbarPx = 80;
    public const int DotIntervalMs = 150;
    public const int DotsMax = 18;
    public const int WaveBars = 18;
    public const int WaveIntervalMs = 90;
    public const double WaveMinH = 3.0;
    public const double WaveMaxH = 18.0;
    public const double WaveBarWidth = 2.0;
    public const double WaveBarGap = 1.0;
    public const int SampleRate = 16000;
    public const int ChunkMs = 100;
    public const int BytesPerSecond = 32000;
    public const double MinSeconds = 0.3;
}
