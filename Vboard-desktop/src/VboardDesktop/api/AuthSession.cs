using System;
using System.Threading;
using System.Threading.Tasks;

namespace VboardDesktop.Api;

/// <summary>Holds tokens in memory, vault on disk. One refresh at a time, so a
/// double-401 can never fire two refreshes and burn the session. Never logs secrets.</summary>
internal sealed class AuthSession : IDisposable
{
    private readonly AuthStore _store = new AuthStore();
    private readonly SemaphoreSlim _refreshLock = new SemaphoreSlim(1, 1);
    private string? _access;
    private string? _refresh;
    private bool _loaded;
    private bool _disposed;

    public bool HasSession()
    {
        try
        {
            if (!string.IsNullOrEmpty(_refresh))
            {
                return true;
            }

            return _store.HasSession();
        }
        catch
        {
            return false;
        }
    }

    public Task<string?> GetAccessTokenAsync()
    {
        try
        {
            LoadOnce();
            return Task.FromResult(_access);
        }
        catch
        {
            return Task.FromResult<string?>(null);
        }
    }

    public async Task<bool> SignInAsync(string idToken, string deviceId, CancellationToken ct = default)
    {
        try
        {
            using var client = new AuthClient();
            AuthTokens? tokens = await client.GoogleLoginAsync(idToken, deviceId, ct).ConfigureAwait(false);
            if (tokens == null)
            {
                return false;
            }

            if (!_store.SaveTokens(tokens.AccessToken, tokens.RefreshToken))
            {
                return false;
            }

            _access = tokens.AccessToken;
            _refresh = tokens.RefreshToken;
            _loaded = true;
            return true;
        }
        catch
        {
            return false;
        }
    }

    public async Task<string?> RefreshAsync(string deviceId, CancellationToken ct = default)
    {
        try
        {
            await _refreshLock.WaitAsync(ct).ConfigureAwait(false);
        }
        catch
        {
            return null;
        }

        try
        {
            try
            {
                LoadOnce();
                if (string.IsNullOrEmpty(_refresh))
                {
                    return null;
                }

                using var client = new AuthClient();
                AuthTokens? tokens = await client.RefreshAsync(_refresh, deviceId, ct).ConfigureAwait(false);
                if (tokens == null)
                {
                    _store.Clear();
                    _access = null;
                    _refresh = null;
                    return null;
                }

                if (!_store.SaveTokens(tokens.AccessToken, tokens.RefreshToken))
                {
                    return null;
                }

                _access = tokens.AccessToken;
                _refresh = tokens.RefreshToken;
                return _access;
            }
            catch
            {
                return null;
            }
        }
        finally
        {
            try
            {
                _refreshLock.Release();
            }
            catch
            {
            }
        }
    }

    public async Task SignOutAsync(string deviceId, CancellationToken ct = default)
    {
        try
        {
            LoadOnce();
            if (!string.IsNullOrEmpty(_access))
            {
                try
                {
                    using var client = new AuthClient();
                    await client.LogoutAsync(_access, deviceId, ct).ConfigureAwait(false);
                }
                catch
                {
                }
            }
        }
        catch
        {
        }
        finally
        {
            try
            {
                _store.Clear();
            }
            catch
            {
            }

            _access = null;
            _refresh = null;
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
            _refreshLock.Dispose();
        }
        catch
        {
        }
    }

    private void LoadOnce()
    {
        if (_loaded)
        {
            return;
        }

        _loaded = true;
        try
        {
            var kept = _store.LoadTokens();
            _access = kept.AccessToken;
            _refresh = kept.RefreshToken;
        }
        catch
        {
            _access = null;
            _refresh = null;
        }
    }
}
