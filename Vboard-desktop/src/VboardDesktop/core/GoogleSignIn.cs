using System;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace VboardDesktop.Core;

/// <summary>Google sign-in for a desktop app: system browser, loopback, PKCE.
/// Raw sockets need no admin rights. Never logs codes, verifiers, or tokens.</summary>
internal static class GoogleSignIn
{
    public sealed class Result
    {
        public bool Ok;
        public string? IdToken;
        public bool Cancelled;
    }

    public static async Task<Result> SignInAsync(string clientId, string? clientSecret, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(clientId))
        {
            return new Result();
        }

        string verifier = NewCode();
        string challenge = Challenge(verifier);
        string state = NewCode();
        var listener = new TcpListener(IPAddress.Loopback, 0);
        try
        {
            listener.Start();
            int port = ((IPEndPoint)listener.LocalEndpoint).Port;
            string redirect = "http://127.0.0.1:" + port + "/";
            string authUrl = Config.AuthConfig.GoogleAuthUrl
                + "?response_type=code"
                + "&client_id=" + Uri.EscapeDataString(clientId.Trim())
                + "&redirect_uri=" + Uri.EscapeDataString(redirect)
                + "&scope=" + Uri.EscapeDataString(Config.AuthConfig.GoogleScope)
                + "&state=" + state
                + "&code_challenge=" + challenge
                + "&code_challenge_method=S256";
            try
            {
                Process.Start(new ProcessStartInfo { FileName = authUrl, UseShellExecute = true });
            }
            catch
            {
                return new Result();
            }

            string? code = await WaitForCodeAsync(listener, state, ct).ConfigureAwait(false);
            if (code == null)
            {
                return new Result { Cancelled = true };
            }

            string? idToken = await ExchangeAsync(clientId, clientSecret, code, verifier, redirect, ct).ConfigureAwait(false);
            if (string.IsNullOrEmpty(idToken))
            {
                return new Result();
            }

            return new Result { Ok = true, IdToken = idToken };
        }
        catch
        {
            return new Result();
        }
        finally
        {
            try
            {
                listener.Stop();
            }
            catch
            {
            }
        }
    }

    private static async Task<string?> WaitForCodeAsync(TcpListener listener, string state, CancellationToken ct)
    {
        try
        {
            var acceptTask = listener.AcceptTcpClientAsync();
            var done = await Task.WhenAny(
                acceptTask,
                Task.Delay(TimeSpan.FromSeconds(Config.AuthConfig.LoopbackTimeoutSec), ct)).ConfigureAwait(false);
            if (done != acceptTask)
            {
                try
                {
                    listener.Stop();
                }
                catch
                {
                }

                return null;
            }

            using var client = await acceptTask.ConfigureAwait(false);
            using var stream = client.GetStream();
            string? path = ReadRequestPath(stream);
            string? code = null;
            bool denied = false;
            if (path != null)
            {
                int q = path.IndexOf('?');
                if (q >= 0)
                {
                    string query = path.Substring(q + 1);
                    code = QueryValue(query, "code");
                    denied = QueryValue(query, "error") != null;
                    if (QueryValue(query, "state") != state)
                    {
                        code = null;
                    }
                }
            }

            WriteReply(stream, code != null);
            if (denied)
            {
                return null;
            }

            return code;
        }
        catch
        {
            return null;
        }
    }

    private static string? ReadRequestPath(NetworkStream stream)
    {
        try
        {
            var reader = new StreamReader(stream, Encoding.ASCII, false, 1024, true);
            string? first = null;
            for (int i = 0; i < 50; i++)
            {
                string? line = reader.ReadLine();
                if (line == null || line.Length == 0)
                {
                    break;
                }

                if (first == null)
                {
                    first = line;
                }
            }

            if (first == null || !first.StartsWith("GET ", StringComparison.Ordinal))
            {
                return null;
            }

            int end = first.IndexOf(' ', 4);
            if (end <= 4 || first.Length > 4096)
            {
                return null;
            }

            return first.Substring(4, end - 4);
        }
        catch
        {
            return null;
        }
    }

    private static void WriteReply(NetworkStream stream, bool ok)
    {
        try
        {
            string text = ok
                ? "Signed in. You can close this tab and return to Vboard."
                : "Sign-in did not finish. You can close this tab and try again in Vboard.";
            string body = "<html><body style=\"font-family:sans-serif\">" + text + "</body></html>";
            byte[] bytes = Encoding.UTF8.GetBytes(body);
            string head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "
                + bytes.Length + "\r\nConnection: close\r\n\r\n";
            byte[] headBytes = Encoding.ASCII.GetBytes(head);
            stream.Write(headBytes, 0, headBytes.Length);
            stream.Write(bytes, 0, bytes.Length);
        }
        catch
        {
        }
    }

    private static string? QueryValue(string query, string name)
    {
        string[] pairs = query.Split('&');
        for (int i = 0; i < pairs.Length; i++)
        {
            string pair = pairs[i];
            int eq = pair.IndexOf('=');
            if (eq <= 0)
            {
                continue;
            }

            if (pair.Substring(0, eq) == name)
            {
                try
                {
                    return Uri.UnescapeDataString(pair.Substring(eq + 1));
                }
                catch
                {
                    return null;
                }
            }
        }

        return null;
    }

    private static async Task<string?> ExchangeAsync(
        string clientId, string? clientSecret, string code, string verifier, string redirect, CancellationToken ct)
    {
        try
        {
            using var http = new System.Net.Http.HttpClient
            {
                Timeout = TimeSpan.FromSeconds(Config.AppConfig.BackendTimeoutSec),
            };
            var fields = new System.Collections.Generic.List<System.Collections.Generic.KeyValuePair<string, string>>
            {
                new System.Collections.Generic.KeyValuePair<string, string>("code", code),
                new System.Collections.Generic.KeyValuePair<string, string>("client_id", clientId.Trim()),
                new System.Collections.Generic.KeyValuePair<string, string>("code_verifier", verifier),
                new System.Collections.Generic.KeyValuePair<string, string>("redirect_uri", redirect),
                new System.Collections.Generic.KeyValuePair<string, string>("grant_type", "authorization_code"),
            };
            if (!string.IsNullOrWhiteSpace(clientSecret))
            {
                fields.Add(new System.Collections.Generic.KeyValuePair<string, string>("client_secret", clientSecret));
            }

            using var form = new System.Net.Http.FormUrlEncodedContent(fields);
            using var res = await http.PostAsync(Config.AuthConfig.GoogleTokenUrl, form, ct).ConfigureAwait(false);
            if (!res.IsSuccessStatusCode)
            {
                return null;
            }

            using var body = await res.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
            using var doc = await JsonDocument.ParseAsync(body, cancellationToken: ct).ConfigureAwait(false);
            if (doc.RootElement.TryGetProperty("id_token", out var prop)
                && prop.ValueKind == JsonValueKind.String)
            {
                return prop.GetString();
            }

            return null;
        }
        catch
        {
            return null;
        }
    }

    private static string NewCode()
    {
        byte[] bytes = new byte[32];
        RandomNumberGenerator.Fill(bytes);
        return Base64Url(bytes);
    }

    private static string Challenge(string verifier)
    {
        using var sha = SHA256.Create();
        return Base64Url(sha.ComputeHash(Encoding.ASCII.GetBytes(verifier)));
    }

    private static string Base64Url(byte[] bytes)
    {
        return Convert.ToBase64String(bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_');
    }
}
