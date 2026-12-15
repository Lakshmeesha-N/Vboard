namespace VboardDesktop.Config;

/// <summary>Bubble-only defaults. Separate from AppConfig so Step 1 adds
/// new files only and never edits streaming-touched files.</summary>
internal static class BubbleConfig
{
    public const double BubbleWidth = 116.0;
    public const double BubbleHeight = 64.0;
    public const double CornerRadius = 32.0;
    public const string VoiceLabel = "Voice";
    public const string CleanupLabel = "Clean up";

    // Win32 no-focus flags. No magic numbers in the window code.
    public const int GwlExStyle = -20;
    public const int WsExNoActivate = 0x08000000;
    public const int WmMouseActivate = 0x0021;
    public const int MaNoActivate = 3;
}
