using System;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace VboardDesktop.Api;

/// <summary>What a login or refresh gave back. Null means the call failed.</summary>
internal sealed class AuthTokens
{
    public string AccessToken = string.Empty;
    public string RefreshToken = string.Empty;
}

/// <summary>Account HTTP calls. Counts only in logs, never tokens or text.</summary>
internal sealed class AuthClient : IDisposable
{
    private readonly HttpClient _http;
    private bool _disposed;

    public AuthClient()
    {
        _http = new HttpClient
        {
            BaseAddress = new Uri(Config.BackendOptions.Current.BackendUrl),
            Timeout = TimeSpan.FromSeconds(Config.AppConfig.BackendTimeoutSec),
        };
    }

    public async Task<AuthTokens?> GoogleLoginAsync(string idToken, string deviceId, CancellationToken ct = default)
    {
        try
        {
            string json = JsonSerializer.Serialize(new
            {
                id_token = idToken,
                device_id = deviceId,
                app_version = AppVersion(),
            });
            using var res = await PostJsonAsync("/v1/auth/google", json, null, ct).ConfigureAwait(false);
            return await ReadTokensAsync(res, ct).ConfigureAwait(false);
        }
        catch
        {
            return null;
        }
    }

    public async Task<AuthTokens?> RefreshAsync(string refreshToken, string deviceId, CancellationToken ct = default)
    {
        try
        {
            string json = JsonSerializer.Serialize(new
            {
                refresh_token = refreshToken,
                device_id = deviceId,
            });
            using var res = await PostJsonAsync("/v1/auth/refresh", json, null, ct).ConfigureAwait(false);
            return await ReadTokensAsync(res, ct).ConfigureAwait(false);
        }
        catch
        {
            return null;
        }
    }

    public async Task LogoutAsync(string accessToken, string deviceId, CancellationToken ct = default)
    {
        try
        {
            string json = JsonSerializer.Serialize(new { device_id = deviceId });
            using var res = await PostJsonAsync("/v1/auth/logout", json, accessToken, ct).ConfigureAwait(false);
        }
        catch
        {
        }
    }

    public async Task<string?> GetMeJsonAsync(string accessToken, CancellationToken ct = default)
    {
        try
        {
            using var req = new HttpRequestMessage(HttpMethod.Get, "/v1/me");
            req.Headers.Authorization = new System.Net.Http.Headers.AuthenticationHeaderValue("Bearer", accessToken);
            using var res = await _http.SendAsync(req, ct).ConfigureAwait(false);
            if (!res.IsSuccessStatusCode)
            {
                return null;
            }

            return await res.Content.ReadAsStringAsync(ct).ConfigureAwait(false);
        }
        catch
        {
            return null;
        }
    }

    public void Dispose()
    {
        if (_disposed)
        {
            return;
        }

        _disposed = true;
        _http.Dispose();
    }

    private async Task<HttpResponseMessage> PostJsonAsync(string path, string json, string? bearer, CancellationToken ct)
    {
        using var content = new StringContent(json, Encoding.UTF8, "application/json");
        using var req = new HttpRequestMessage(HttpMethod.Post, path) { Content = content };
        if (!string.IsNullOrEmpty(bearer))
        {
            req.Headers.Authorization = new System.Net.Http.Headers.AuthenticationHeaderValue("Bearer", bearer);
        }

        return await _http.SendAsync(req, ct).ConfigureAwait(false);
    }

    private static async Task<AuthTokens?> ReadTokensAsync(HttpResponseMessage res, CancellationToken ct)
    {
        try
        {
            if (!res.IsSuccessStatusCode)
            {
                return null;
            }

            using var body = await res.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
            using var doc = await JsonDocument.ParseAsync(body, cancellationToken: ct).ConfigureAwait(false);
            var root = doc.RootElement;
            if (!root.TryGetProperty("access_token", out var accessProp)
                || accessProp.ValueKind != JsonValueKind.String
                || !root.TryGetProperty("refresh_token", out var refreshProp)
                || refreshProp.ValueKind != JsonValueKind.String)
            {
                return null;
            }

            string? access = accessProp.GetString();
            string? refresh = refreshProp.GetString();
            if (string.IsNullOrEmpty(access) || string.IsNullOrEmpty(refresh))
            {
                return null;
            }

            return new AuthTokens { AccessToken = access, RefreshToken = refresh };
        }
        catch
        {
            return null;
        }
    }

    private static string? AppVersion()
    {
        try
        {
            string? version = typeof(AuthClient).Assembly.GetName().Version?.ToString();
            return string.IsNullOrWhiteSpace(version) ? null : version;
        }
        catch
        {
            return null;
        }
    }
}
