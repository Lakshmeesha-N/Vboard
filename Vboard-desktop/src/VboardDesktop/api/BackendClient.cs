using System;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace VboardDesktop.Api;

/// <summary>Talks to the local backend. Counts only in logs, never sound or text.</summary>
internal sealed class BackendClient : IDisposable
{
    private readonly HttpClient _http;
    private bool _disposed;

    public BackendClient()
    {
        _http = new HttpClient
        {
            BaseAddress = new Uri(Config.AppConfig.BackendUrl),
            Timeout = TimeSpan.FromSeconds(Config.AppConfig.BackendTimeoutSec),
        };
    }

    public async Task<(string? Text, string? FailNote)> SendProcessAsync(byte[] wav, string deviceId, CancellationToken ct = default)
    {
        using var form = new MultipartFormDataContent();
        var audio = new ByteArrayContent(wav);
        audio.Headers.ContentType = new MediaTypeHeaderValue("audio/x-wav");
        form.Add(audio, "audio", "recording.wav");
        form.Add(new StringContent(deviceId), "device_id");

        HttpResponseMessage res;
        try
        {
            res = await _http.PostAsync("/v1/process", form, ct).ConfigureAwait(false);
        }
        catch
        {
            return (null, Config.AppConfig.SendFailed);
        }

        using (res)
        {
            int code = (int)res.StatusCode;
            if (code == 429)
            {
                return (null, Config.AppConfig.LimitNote);
            }

            if (code == 413)
            {
                return (null, Config.AppConfig.TooLongNote);
            }

            if (code == 400)
            {
                return (null, Config.AppConfig.DidNotCatch);
            }

            if (!res.IsSuccessStatusCode)
            {
                return (null, Config.AppConfig.SendFailed);
            }

            try
            {
                using var stream = await res.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
                using var doc = await JsonDocument.ParseAsync(stream, cancellationToken: ct).ConfigureAwait(false);
                var root = doc.RootElement;
                string? note = null;
                if (root.TryGetProperty("note", out var noteProp) && noteProp.ValueKind == JsonValueKind.String)
                {
                    note = noteProp.GetString();
                }

                if (root.TryGetProperty("action", out var action) && action.ValueKind != JsonValueKind.Null)
                {
                    if (action.TryGetProperty("text", out var textProp) && textProp.ValueKind == JsonValueKind.String)
                    {
                        string? text = textProp.GetString();
                        if (!string.IsNullOrWhiteSpace(text))
                        {
                            return (text, note);
                        }
                    }
                }

                return (null, Config.AppConfig.DidNotCatch);
            }
            catch
            {
                return (null, Config.AppConfig.SendFailed);
            }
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
}
