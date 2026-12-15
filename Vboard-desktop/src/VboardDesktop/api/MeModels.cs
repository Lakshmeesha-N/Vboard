using System;
using System.Text.Json;

namespace VboardDesktop.Api;

/// <summary>Account display strings. Never throws; unknown shapes become dashes.</summary>
public sealed class MeView
{
    public string Name = "—";
    public string Email = string.Empty;
    public string Plan = "—";
    public string VoiceLine = "—";
    public string StreakLine = "—";
}

/// <summary>Parses GET /v1/me into display strings. Pure: no network, no logging.</summary>
internal static class MeModels
{
    private const string Dash = "—";

    public static MeView Parse(string? json)
    {
        var view = new MeView();
        if (string.IsNullOrWhiteSpace(json))
        {
            return view;
        }

        try
        {
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (root.TryGetProperty("user", out var user) && user.ValueKind == JsonValueKind.Object)
            {
                string? name = ReadString(user, "name");
                string? email = ReadString(user, "email");
                if (!string.IsNullOrWhiteSpace(name))
                {
                    view.Name = name!;
                }

                if (!string.IsNullOrWhiteSpace(email))
                {
                    view.Email = email!;
                }
            }

            string? plan = ReadString(root, "plan");
            if (!string.IsNullOrWhiteSpace(plan))
            {
                view.Plan = plan!;
            }

            if (root.TryGetProperty("voice", out var voice) && voice.ValueKind == JsonValueKind.Object)
            {
                string used = ReadNumber(voice, "words_used");
                string limit = ReadNumber(voice, "words_limit");
                string? resets = ReadString(voice, "resets_at");
                view.VoiceLine = used + " of " + limit + " words · resets " + ShortDate(resets);
            }

            if (root.TryGetProperty("streak_days", out var streak) && streak.ValueKind == JsonValueKind.Number)
            {
                view.StreakLine = "Day streak: " + streak.ToString();
            }
        }
        catch
        {
        }

        return view;
    }

    private static string? ReadString(JsonElement parent, string name)
    {
        try
        {
            if (parent.TryGetProperty(name, out var prop) && prop.ValueKind == JsonValueKind.String)
            {
                return prop.GetString();
            }
        }
        catch
        {
        }

        return null;
    }

    private static string ReadNumber(JsonElement parent, string name)
    {
        try
        {
            if (parent.TryGetProperty(name, out var prop) && prop.ValueKind == JsonValueKind.Number)
            {
                return prop.ToString();
            }
        }
        catch
        {
        }

        return Dash;
    }

    private static string ShortDate(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw))
        {
            return Dash;
        }

        string text = raw!.Trim();
        int cut = text.IndexOf('T');
        if (cut > 0)
        {
            text = text.Substring(0, cut);
        }

        return text.Length <= 24 ? text : text.Substring(0, 24);
    }
}
