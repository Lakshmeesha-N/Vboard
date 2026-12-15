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
            BaseAddress = new Uri(Config.BackendOptions.Current.BackendUrl),
            Timeout = TimeSpan.FromSeconds(Config.AppConfig.BackendTimeoutSec),
        };
    }

    public async Task<VoiceResult> SendProcessAsync(
        byte[] wav, string deviceId, string? contextText, CancellationToken ct = default)
    {
        using var form = new MultipartFormDataContent();
        var audio = new ByteArrayContent(wav);
        audio.Headers.ContentType = new MediaTypeHeaderValue("audio/x-wav");
        form.Add(audio, "audio", "recording.wav");
        form.Add(new StringContent(deviceId), "device_id");
        if (!string.IsNullOrWhiteSpace(contextText))
        {
            form.Add(new StringContent(contextText), "context_text");
        }

        HttpResponseMessage res;
        try
        {
            res = await _http.PostAsync("/v1/process", form, ct).ConfigureAwait(false);
        }
        catch
        {
            return VoiceResult.Fail(0, Config.AppConfig.SendFailed);
        }

        using (res)
        {
            int code = (int)res.StatusCode;
            if (code == 429)
            {
                return VoiceResult.Fail(code, Config.AppConfig.LimitNote);
            }

            if (code == 413)
            {
                return VoiceResult.Fail(code, Config.AppConfig.TooLongNote);
            }

            if (code == 400)
            {
                return VoiceResult.Fail(code, Config.AppConfig.DidNotCatch);
            }

            if (!res.IsSuccessStatusCode)
            {
                return VoiceResult.Fail(code, Config.AppConfig.SendFailed);
            }

            try
            {
                var result = new VoiceResult { Status = code };
                using var stream = await res.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
                using var doc = await JsonDocument.ParseAsync(stream, cancellationToken: ct).ConfigureAwait(false);
                var root = doc.RootElement;
                if (root.TryGetProperty("action", out var action))
                {
                    VoiceResult.ReadAction(action, result);
                }

                if (string.IsNullOrWhiteSpace(result.Text))
                {
                    return VoiceResult.Fail(code, Config.AppConfig.DidNotCatch);
                }

                return result;
            }
            catch
            {
                return VoiceResult.Fail(code, Config.AppConfig.SendFailed);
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
