using System;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;

namespace VboardDesktop.Core;

/// <summary>Reads and replaces the user's selected text with copy/paste.
/// Call on the UI thread. The clipboard is borrowed and always given back.
/// Terminals are never touched: there Ctrl+C means interrupt, not copy.</summary>
internal static class Selection
{
    private static readonly string[] TerminalNames = new[]
    {
        "WindowsTerminal", "wt", "cmd", "powershell", "pwsh", "mintty",
        "Alacritty", "wezterm-gui", "ConEmu64", "ConEmu", "Hyper", "Tabby",
    };

    [DllImport("user32.dll")]
    private static extern IntPtr GetForegroundWindow();

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint processId);

    public static string? Read()
    {
        if (IsTerminalForeground())
        {
            return null;
        }

        IDataObject? saved = null;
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
                Clipboard.Clear();
            }
            catch
            {
                return null;
            }

            try
            {
                SendKeys.SendWait("^c");
            }
            catch
            {
                return null;
            }

            Thread.Sleep(Config.AppConfig.SelectWaitMs);
            try
            {
                if (Clipboard.ContainsText())
                {
                    string text = Clipboard.GetText();
                    return string.IsNullOrEmpty(text) ? null : text;
                }
            }
            catch
            {
            }

            return null;
        }
        finally
        {
            Restore(saved);
        }
    }

    /// <summary>Grabs the word just before the cursor for context, then puts the
    /// cursor exactly back. Null when there is nothing there or it is a terminal.</summary>
    public static string? ReadPreviousWord()
    {
        if (IsTerminalForeground())
        {
            return null;
        }

        IDataObject? saved = null;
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
                SendKeys.SendWait("^+{LEFT}");
            }
            catch
            {
                return null;
            }

            Thread.Sleep(Config.AppConfig.SelectWaitMs);
            string? word = null;
            try
            {
                if (Clipboard.ContainsText())
                {
                    word = Clipboard.GetText();
                }
            }
            catch
            {
            }

            try
            {
                SendKeys.SendWait("{RIGHT}");
            }
            catch
            {
            }

            if (string.IsNullOrWhiteSpace(word))
            {
                return null;
            }

            word = word!.Trim();
            return word.Length == 0 ? null : word;
        }
        finally
        {
            Restore(saved);
        }
    }

    private static bool IsTerminalForeground()
    {
        try
        {
            IntPtr handle = GetForegroundWindow();
            if (handle == IntPtr.Zero)
            {
                return false;
            }

            GetWindowThreadProcessId(handle, out uint pid);
            string name;
            try
            {
                name = System.Diagnostics.Process.GetProcessById((int)pid).ProcessName;
            }
            catch
            {
                return false;
            }

            for (int i = 0; i < TerminalNames.Length; i++)
            {
                if (string.Equals(name, TerminalNames[i], StringComparison.OrdinalIgnoreCase))
                {
                    return true;
                }
            }

            return false;
        }
        catch
        {
            return false;
        }
    }

    public static bool Replace(string text)
    {
        IDataObject? saved = null;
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
            Restore(saved);
        }
    }

    public static string ReplaceNth(string source, string find, string replacement, int which)
    {
        try
        {
            if (string.IsNullOrEmpty(source) || string.IsNullOrEmpty(find))
            {
                return source;
            }

            if (which < 1)
            {
                which = 1;
            }

            int index = -1;
            int from = 0;
            for (int i = 0; i < which; i++)
            {
                index = source.IndexOf(find, from, StringComparison.Ordinal);
                if (index < 0)
                {
                    return source;
                }

                from = index + find.Length;
            }

            return source.Substring(0, index) + replacement + source.Substring(index + find.Length);
        }
        catch
        {
            return source;
        }
    }

    private static void Restore(IDataObject? saved)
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
