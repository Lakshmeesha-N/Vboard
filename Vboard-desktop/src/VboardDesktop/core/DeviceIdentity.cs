using System;
using System.IO;

namespace VboardDesktop.Core;

/// <summary>One stable device id per machine, saved in AppData.
/// The backend ties refresh sessions and rate limits to it, so it must not change.</summary>
internal static class DeviceIdentity
{
    public static string GetOrCreate()
    {
        try
        {
            string path = DevicePath();
            if (File.Exists(path))
            {
                string saved = File.ReadAllText(path).Trim();
                if (IsValid(saved))
                {
                    return saved;
                }
            }

            string fresh = Guid.NewGuid().ToString("N");
            string? dir = Path.GetDirectoryName(path);
            if (dir != null)
            {
                Directory.CreateDirectory(dir);
            }

            File.WriteAllText(path, fresh);
            return fresh;
        }
        catch
        {
            return Guid.NewGuid().ToString("N");
        }
    }

    private static string DevicePath()
    {
        return Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            Config.AppConfig.TipFlagDir,
            Config.AuthConfig.DeviceFile);
    }

    private static bool IsValid(string id)
    {
        if (id.Length < 1 || id.Length > 64)
        {
            return false;
        }

        for (int i = 0; i < id.Length; i++)
        {
            char c = id[i];
            bool ok = (c >= 'a' && c <= 'z')
                || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9')
                || c == '_' || c == '-';
            if (!ok)
            {
                return false;
            }
        }

        return true;
    }
}
