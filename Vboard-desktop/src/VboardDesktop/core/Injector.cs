using System;
using System.Threading;
using System.Windows.Forms;

namespace VboardDesktop.Core;

/// <summary>Types text where the cursor blinks, then gives the clipboard back.</summary>
internal interface IInjector
{
    bool InsertText(string text);
}

/// <summary>Paste trick: borrow clipboard, paste, return it. Nothing is kept.</summary>
internal sealed class ClipboardInjector : IInjector
{
    public bool InsertText(string text)
    {
        System.Windows.Forms.IDataObject? saved = null;
        try
        {
            saved = Clipboard.GetDataObject();
        }
        catch
        {
        }

        try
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
        finally
        {
            try
            {
                Thread.Sleep(Config.AppConfig.ClipboardBackMs);
                if (saved != null)
                {
                    Clipboard.SetDataObject(saved, true);
                }
                else
                {
                    Clipboard.Clear();
                }
            }
            catch
            {
            }
        }
    }
}
