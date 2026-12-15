using System;
using System.Globalization;
using System.IO;

namespace VboardDesktop.Ui;

/// <summary>Remembers the bubble spot. A tiny text file in AppData, never the user.</summary>
internal static class BubbleSpot
{
    public static bool TryLoad(double width, double height, out double left, out double top)
    {
        left = 0;
        top = 0;
        try
        {
            string path = SpotPath();
            if (!File.Exists(path))
            {
                return false;
            }

            string[] parts = File.ReadAllText(path).Split(',');
            if (parts.Length != 2)
            {
                return false;
            }

            if (!double.TryParse(parts[0], NumberStyles.Float, CultureInfo.InvariantCulture, out left))
            {
                return false;
            }

            if (!double.TryParse(parts[1], NumberStyles.Float, CultureInfo.InvariantCulture, out top))
            {
                return false;
            }

            ClampToScreen(width, height, ref left, ref top);
            return true;
        }
        catch
        {
            return false;
        }
    }

    public static void Save(double left, double top)
    {
        try
        {
            string path = SpotPath();
            string? dir = Path.GetDirectoryName(path);
            if (dir != null)
            {
                Directory.CreateDirectory(dir);
            }

            File.WriteAllText(
                path,
                left.ToString(CultureInfo.InvariantCulture) + "," + top.ToString(CultureInfo.InvariantCulture));
        }
        catch
        {
        }
    }

    public static void DefaultSpot(double width, double height, out double left, out double top)
    {
        var area = System.Windows.SystemParameters.WorkArea;
        left = area.Right - width - Config.BubbleConfig.ScreenMargin;
        top = area.Bottom - height - Config.BubbleConfig.ScreenMargin;
        ClampToScreen(width, height, ref left, ref top);
    }

    internal static void ClampToScreen(double width, double height, ref double left, ref double top)
    {
        var area = System.Windows.SystemParameters.WorkArea;
        if (left < area.Left)
        {
            left = area.Left;
        }

        if (top < area.Top)
        {
            top = area.Top;
        }

        if (left + width > area.Right)
        {
            left = area.Right - width;
        }

        if (top + height > area.Bottom)
        {
            top = area.Bottom - height;
        }
    }

    private static string SpotPath()
    {
        return Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            Config.AppConfig.TipFlagDir,
            Config.BubbleConfig.SpotFile);
    }
}
