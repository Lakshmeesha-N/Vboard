using System;
using System.IO;

namespace VboardDesktop.Core;

/// <summary>One-time first-run tip. A tiny flag file, never the user.</summary>
internal static class FirstRunTip
{
    public static bool ShouldShow()
    {
        try
        {
            string dir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                Config.AppConfig.TipFlagDir);
            string flag = Path.Combine(dir, Config.AppConfig.TipFlagFile);
            if (File.Exists(flag))
            {
                return false;
            }

            Directory.CreateDirectory(dir);
            File.WriteAllText(flag, "1");
            return true;
        }
        catch
        {
            return false;
        }
    }
}
