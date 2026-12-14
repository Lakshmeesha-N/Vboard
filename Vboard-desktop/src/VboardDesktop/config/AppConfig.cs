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
    public const string HotkeyInUse = "Hotkey already in use.";
    public const string TrayTitle = "Vboard";
    public const int BalloonTimeoutMs = 1500;
    public const int HotkeyId = 1;
    public const int HotkeyModifier = 0x0001 | 0x0002;
    public const int HotkeyKey = 0x4A;
    public const int WmHotkey = 0x0312;
    public const int PopupGapAboveTaskbarPx = 80;
}
