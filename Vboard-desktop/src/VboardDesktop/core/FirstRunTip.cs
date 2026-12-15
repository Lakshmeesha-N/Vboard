using System;
using System.IO;

namespace VboardDesktop.Core;

/// <summary>One-time first-run tip. A tiny flag file, never the user.</summary>
internal static class FirstRunTip
{
    public static bool ShouldShow()
    {
        return ShouldShowOnce(Config.AppConfig.TipFlagFile);
    }

    public static bool ShouldShowSetup()
    {
        return ShouldShowOnce(Config.AppConfig.SetupFlagFile);
    }

    private static bool ShouldShowOnce(string flagFile)
    {
        try
        {
            string dir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                Config.AppConfig.TipFlagDir);
            string flag = Path.Combine(dir, flagFile);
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
