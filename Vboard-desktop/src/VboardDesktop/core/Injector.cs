using System;
using System.Threading;
using System.Windows.Forms;

namespace VboardDesktop.Core;

/// <summary>Types text where the cursor blinks. The text stays in the clipboard.</summary>
internal interface IInjector
{
    bool InsertText(string text);
}

/// <summary>Paste trick: copy, paste, keep the copy for a manual paste.</summary>
internal sealed class ClipboardInjector : IInjector
{
    public bool InsertText(string text)
    {
        try
        {
            Clipboard.SetText(text);
        }
        catch
        {
            return false;
        }

        try
        {
            SendKeys.SendWait("^v");
        }
        catch
        {
            return false;
        }

        Thread.Sleep(Config.AppConfig.PasteWaitMs);
        return true;
    }

    /// <summary>Fallback only: leaves the text in the clipboard for a manual paste.</summary>
    public bool CopyText(string text)
    {
        try
        {
            Clipboard.SetText(text);
            return true;
        }
        catch
        {
            return false;
        }
    }
}
