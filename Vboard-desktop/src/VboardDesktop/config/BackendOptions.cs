using System;
using System.IO;
using System.Text.Json;

namespace VboardDesktop.Config;

/// <summary>Backend URL plus Google client ID, from %AppData%/Vboard/settings.json.
/// Missing file or bad values fall back to built-in defaults, so M1 keeps working.</summary>
internal sealed class BackendOptions
{
    public string BackendUrl { get; set; } = AppConfig.BackendUrl;
    public string GoogleClientId { get; set; } = "396353696260-v21raciurnq6aitl4upqh2t87imuj36n.apps.googleusercontent.com";
    public string ClientSecret { get; set; } = string.Empty;

    private static BackendOptions? _current;

    public static BackendOptions Current
    {
        get
        {
            if (_current == null)
            {
                _current = Load();
            }

            return _current;
        }
    }

    public static BackendOptions Load()
    {
        var options = new BackendOptions();
        try
        {
            string path = SettingsPath();
            if (!File.Exists(path))
            {
                return options;
            }

            using var doc = JsonDocument.Parse(File.ReadAllText(path));
            var root = doc.RootElement;
            if (root.TryGetProperty(AuthConfig.BackendUrlKey, out var urlProp)
                && urlProp.ValueKind == JsonValueKind.String
                && IsHttpUrl(urlProp.GetString()))
            {
                options.BackendUrl = urlProp.GetString()!.Trim().TrimEnd('/');
            }

            if (root.TryGetProperty(AuthConfig.GoogleClientIdKey, out var idProp)
                && idProp.ValueKind == JsonValueKind.String)
            {
                options.GoogleClientId = (idProp.GetString() ?? string.Empty).Trim();
            }

            if (root.TryGetProperty(AuthConfig.ClientSecretKey, out var secretProp)
                && secretProp.ValueKind == JsonValueKind.String)
            {
                options.ClientSecret = (secretProp.GetString() ?? string.Empty).Trim();
            }
        }
        catch
        {
        }

        return options;
    }

    public void Save()
    {
        try
        {
            string path = SettingsPath();
            string? dir = Path.GetDirectoryName(path);
            if (dir != null)
            {
                Directory.CreateDirectory(dir);
            }

            string json = JsonSerializer.Serialize(
                this,
                new JsonSerializerOptions { WriteIndented = true });
            File.WriteAllText(path, json);
        }
        catch
        {
        }
    }

    private static string SettingsPath()
    {
        return Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            AppConfig.TipFlagDir,
            AuthConfig.SettingsFile);
    }

    private static bool IsHttpUrl(string? url)
    {
        if (string.IsNullOrWhiteSpace(url))
        {
            return false;
        }

        return Uri.TryCreate(url.Trim(), UriKind.Absolute, out Uri? uri)
            && (uri.Scheme == Uri.UriSchemeHttp || uri.Scheme == Uri.UriSchemeHttps);
    }
}
