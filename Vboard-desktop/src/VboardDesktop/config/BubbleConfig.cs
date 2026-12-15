namespace VboardDesktop.Config;

/// <summary>Bubble-only defaults. Separate from AppConfig so Step 1 adds
/// new files only and never edits streaming-touched files.</summary>
internal static class BubbleConfig
{
    public const double BubbleWidth = 42.0;
    public const double BubbleHeight = 42.0;
    public const double CornerRadius = 21.0;
    public const string VoiceLabel = "Voice";
    public const string SpotFile = "bubble_spot";
    public const double ScreenMargin = 12.0;
    public const double SpotSaveGap = 2.0;
    public const double NoteWidth = 150.0;
    public const int NoteTimeoutMs = 2000;
    public const double PillWidth = 158.0;
    public const double PillHeight = 40.0;
    public const double PillRadius = 20.0;
    public const double PillPadH = 10.0;
    public const double PillPadV = 4.0;
    public const double PillButton = 30.0;
    public const double PillWaveGap = 8.0;
    public const double PillBtnGap = 4.0;
    public const double PillWaveWidth = 60.0;
    public const double PillIconStroke = 2.0;
    public const string PillBackground = "#8C161616";
    public const string PillGhostBg = "#00161616";
    public const string PillBorder = "#2A2A2A";
    public const string PillXBg = "#43434C";
    public const string PillXHover = "#52525C";
    public const string PillCross = "#D8D8DE";
    public const string PillDone = "#FFFFFF";
    public const string PillDoneHover = "#E6E6E6";
    public const string PillCheck = "#1A1A1D";
    public const string PillDot = "#FFFFFF";
    public const string PillSpinner = "#C9CCD6";
    public const string PillRetryText = "#9D8BFF";
    public const int PillCols = 14;
    public const int PillRows = 7;
    public const double PillDotSize = 2.4;
    public const double PillDotGap = 1.5;
    public const double PillColGap = 2.0;
    public const double PillSpinSize = 20.0;
    public const double PillNoteSize = 11.0;
    public const double PillRetrySize = 13.0;
    public const string PillCancelTip = "Cancel";
    public const string PillDoneTip = "Done";
    public const int BusyDelayMs = 300;
    public const int RetryTimeoutMs = 10000;

    // Win32 no-focus flags. No magic numbers in the window code.
    public const int GwlExStyle = -20;
    public const int WsExNoActivate = 0x08000000;
    public const int WmMouseActivate = 0x0021;
    public const int MaNoActivate = 3;
    public const int WmNCHitTest = 0x0084;
    public const int HtClient = 1;
    public const int HtCaption = 2;
}
