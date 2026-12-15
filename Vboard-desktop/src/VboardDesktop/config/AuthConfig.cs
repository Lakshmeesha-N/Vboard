namespace VboardDesktop.Config;

/// <summary>Auth constants: vault names, settings keys, timeouts. No secrets here.</summary>
internal static class AuthConfig
{
    public const string AccessTokenName = "VboardDesktop/access_token";
    public const string RefreshTokenName = "VboardDesktop/refresh_token";
    public const string BackendUrlKey = "BackendUrl";
    public const string GoogleClientIdKey = "GoogleClientId";
    public const string ClientSecretKey = "ClientSecret";
    public const string SettingsFile = "settings.json";
    public const string DeviceFile = "device_id";
    public const int LoopbackTimeoutSec = 120;
    public const string GoogleAuthUrl = "https://accounts.google.com/o/oauth2/v2/auth";
    public const string GoogleTokenUrl = "https://oauth2.googleapis.com/token";
    public const string GoogleScope = "openid email profile";
}
