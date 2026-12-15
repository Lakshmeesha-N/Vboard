using System;
using System.Net.WebSockets;
using System.Text;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace VboardDesktop.Api;

/// <summary>What the live road gave back. Fallback true means try normal HTTP.</summary>
internal sealed class StreamRun
{
    public string? Text;
    public string? Action;
    public string? Find;
    public int Which;
    public string? Note;
    public bool Fallback;
}

/// <summary>Live voice road to the backend. Any break means the HTTP backup takes over.</summary>
internal sealed class StreamClient : IDisposable
{
    private readonly ClientWebSocket _ws = new();
    private bool _disposed;

    public static string ToWsUrl(string httpUrl)
    {
        string t = httpUrl.Trim().TrimEnd('/');
        if (t.StartsWith("http://", StringComparison.OrdinalIgnoreCase))
        {
            return "ws://" + t.Substring("http://".Length) + "/v1/stream";
        }

        if (t.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            return "wss://" + t.Substring("https://".Length) + "/v1/stream";
        }

        throw new InvalidOperationException("Bad backend URL.");
    }

    public async Task ConnectAsync(string deviceId, string? bearer, string? boxText, CancellationToken ct)
    {
        var uri = new Uri(ToWsUrl(Config.BackendOptions.Current.BackendUrl));
        if (!string.IsNullOrEmpty(bearer))
        {
            _ws.Options.SetRequestHeader("Authorization", "Bearer " + bearer);
        }

        await _ws.ConnectAsync(uri, ct).ConfigureAwait(false);
        string start = JsonSerializer.Serialize(new
        {
            type = "start",
            device_id = deviceId,
            box_text = boxText ?? "",
            languages = (string?)null,
            app = (string?)null,
        });
        await SendTextAsync(start, ct).ConfigureAwait(false);
    }

    public async Task SendChunkAsync(byte[] pcm, CancellationToken ct)
    {
        await _ws.SendAsync(new ArraySegment<byte>(pcm), WebSocketMessageType.Binary, true, ct).ConfigureAwait(false);
    }

    public async Task<StreamRun> FinishAsync(CancellationToken ct)
    {
        try
        {
            await SendTextAsync("{\"type\":\"end\"}", ct).ConfigureAwait(false);
        }
        catch
        {
            return new StreamRun { Fallback = true };
        }

        var buf = new byte[8192];
        var sb = new StringBuilder();
        while (!ct.IsCancellationRequested)
        {
            WebSocketReceiveResult res;
            try
            {
                res = await _ws.ReceiveAsync(new ArraySegment<byte>(buf), ct).ConfigureAwait(false);
            }
            catch
            {
                return new StreamRun { Fallback = true };
            }

            if (res.MessageType == WebSocketMessageType.Close)
            {
                return new StreamRun { Fallback = true };
            }

            if (res.MessageType != WebSocketMessageType.Text)
            {
                continue;
            }

            sb.Append(Encoding.UTF8.GetString(buf, 0, res.Count));
            if (!res.EndOfMessage)
            {
                continue;
            }

            string msg = sb.ToString();
            sb.Clear();
            string? type = ReadString(msg, "type");
            if (type == "partial")
            {
                continue;
            }

            if (type == "final")
            {
                var voice = new VoiceResult { Status = 200 };
                try
                {
                    using var doc = JsonDocument.Parse(msg);
                    if (doc.RootElement.TryGetProperty("action", out var action))
                    {
                        VoiceResult.ReadAction(action, voice);
                    }
                }
                catch
                {
                }

                if (string.IsNullOrWhiteSpace(voice.Text))
                {
                    return new StreamRun { Note = Config.AppConfig.DidNotCatch, Fallback = false };
                }

                return new StreamRun
                {
                    Text = voice.Text,
                    Action = voice.Action,
                    Find = voice.Find,
                    Which = voice.Which,
                    Fallback = false,
                };
            }

            if (type == "error")
            {
                return new StreamRun { Fallback = true };
            }
        }

        return new StreamRun { Fallback = true };
    }

    public void Abort()
    {
        try
        {
            _ws.Abort();
        }
        catch
        {
        }
    }

    public void Dispose()
    {
        if (_disposed)
        {
            return;
        }

        _disposed = true;
        try
        {
            _ws.Dispose();
        }
        catch
        {
        }
    }

    private async Task SendTextAsync(string text, CancellationToken ct)
    {
        byte[] bytes = Encoding.UTF8.GetBytes(text);
        await _ws.SendAsync(new ArraySegment<byte>(bytes), WebSocketMessageType.Text, true, ct).ConfigureAwait(false);
    }

    private static string? ReadString(string json, string name)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (doc.RootElement.TryGetProperty(name, out var prop) && prop.ValueKind == JsonValueKind.String)
            {
                return prop.GetString();
            }
        }
        catch
        {
        }

        return null;
    }
}
