using System.Collections.Concurrent;
using VboardDesktop.Api;
using VboardDesktop.Config;
using VboardDesktop.Core;
using VboardDesktop.Ui;

namespace VboardDesktop;

/// <summary>Starts the tray, shows no big window. Every error is a short sentence.</summary>
public partial class App : System.Windows.Application
{
    private TrayIcon? _tray;
    private RecordPill? _recordPill;
    private BubbleWindow? _bubble;
    private IHotkey? _hotkey;
    private IRecorder? _mic;
    private bool _listening;
    private string _deviceId = string.Empty;
    private ConcurrentQueue<byte[]>? _chunks;
    private System.Threading.Tasks.Task<StreamRun>? _streamTask;
    private System.Threading.CancellationTokenSource? _streamCts;
    private byte[]? _lastTake;
    private string? _selectedText;
    private string? _boxText;
    private bool _bubbleWasVisible;
    private AuthSession? _auth;
    private AccountWindow? _account;
    private WelcomeWindow? _welcome;
    private SetupWindow? _setup;

    private void OnStartup(object sender, System.Windows.StartupEventArgs e)
    {
        try
        {
            _deviceId = DeviceIdentity.GetOrCreate();
            _auth = new AuthSession();
            _tray = new TrayIcon();
            _tray.SettingsClicked += () => System.Windows.MessageBox.Show(AppConfig.SettingsSoon, "Vboard");
            _tray.AccountClicked += ShowAccount;
            _tray.QuitClicked += () =>
            {
                try
                {
                    _streamCts?.Cancel();
                }
                catch
                {
                }

                _mic?.Dispose();
                _mic = null;
                _hotkey?.Dispose();
                _recordPill?.Close();
                _bubble?.Close();
                _setup?.Close();
                _setup = null;
                _welcome?.Close();
                _welcome = null;
                if (_account != null)
                {
                    try
                    {
                        _account.Close();
                    }
                    catch
                    {
                    }

                    _account = null;
                }

                _auth?.Dispose();
                _auth = null;
                _tray?.Dispose();
                Shutdown();
            };

            // Bubble places itself from its saved spot; Voice button shares ToggleVoice.
            _bubble = new BubbleWindow();
            _bubble.VoiceClicked += ToggleVoice;
            _bubble.Show();
            _recordPill = new RecordPill();
            _recordPill.DoneClicked += ToggleVoice;
            _recordPill.CancelClicked += CancelRecording;
            _recordPill.RetryClicked += OnRetryClicked;
            _recordPill.NoteDone += EndRecordUi;
            _recordPill.RetryExpired += OnRetryExpired;
            if (NeedsWelcome())
            {
                _bubble?.Hide();
                ShowWelcome();
            }
            else
            {
                _bubble.ShowNote(FirstRunTip.ShouldShow() ? AppConfig.FirstTipText : AppConfig.RunningNote);
            }
            _hotkey = new WindowsHotkey();
            if (!_hotkey.Start())
            {
                _bubble.ShowNote(AppConfig.HotkeyInUse);
            }
            else
            {
                _hotkey.Pressed += OnHotkeyPressed;
            }
        }
        catch (Exception ex)
        {
            try
            {
                string dir = System.IO.Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                    Config.AppConfig.TipFlagDir);
                System.IO.Directory.CreateDirectory(dir);
                System.IO.File.AppendAllText(
                    System.IO.Path.Combine(dir, "error.log"),
                    DateTime.UtcNow.ToString("o") + " startup " + ex.GetType().Name + "\n");
            }
            catch
            {
            }

            System.Windows.MessageBox.Show("Could not start Vboard.", "Vboard");
            Shutdown();
        }
    }

    private void OnHotkeyPressed()
    {
        try
        {
            _setup?.MarkHotkey();
        }
        catch
        {
        }

        ToggleVoice();
    }

    private void ToggleVoice()
    {
        try
        {
            if (!_listening)
            {
                var mic = new NAudioRecorder();
                if (!mic.Start())
                {
                    mic.Dispose();
                    _bubble?.ShowNote(AppConfig.MicFailed);
                    return;
                }

                mic.ChunkReady += OnChunk;
                mic.Loudness += OnLoudness;
                _mic = mic;
                _lastTake = null;
                var queue = new ConcurrentQueue<byte[]>();
                var cts = new System.Threading.CancellationTokenSource(TimeSpan.FromSeconds(AppConfig.StreamTimeoutSec));
                _chunks = queue;
                _streamCts = cts;
                CaptureBoxText();
                _listening = true;
                _bubbleWasVisible = _bubble?.IsVisible == true;
                _bubble?.Hide();
                if (_bubble != null && _recordPill != null)
                {
                    double pillLeft = _bubble.Left;
                    double pillTop = _bubble.Top;
                    BubbleSpot.ClampToScreen(
                        Config.BubbleConfig.PillWidth, Config.BubbleConfig.PillHeight, ref pillLeft, ref pillTop);
                    _recordPill.Left = pillLeft;
                    _recordPill.Top = pillTop;
                }

                _recordPill?.ShowRecording();
                _recordPill?.Show();
                _streamTask = System.Threading.Tasks.Task.Run(() => StreamRunAsync(queue, cts.Token));
            }
            else
            {
                _listening = false;
                string? selected = _selectedText;
                string? box = _boxText;
                _selectedText = null;
                _boxText = null;
                byte[]? wav = null;
                if (_mic != null)
                {
                    _mic.ChunkReady -= OnChunk;
                    _mic.Loudness -= OnLoudness;
                    wav = _mic.Stop();
                    _mic.Dispose();
                    _mic = null;
                }

                _recordPill?.StartBusyDelay();

                if (wav == null)
                {
                    try
                    {
                        _streamCts?.Cancel();
                    }
                    catch
                    {
                    }

                    _recordPill?.ShowNote(AppConfig.TooShort);
                    return;
                }

                var streamTask = _streamTask;
                var cts = _streamCts;
                byte[] take = wav;
                _ = System.Threading.Tasks.Task.Run(async () =>
                {
                    StreamRun run;
                    try
                    {
                        run = streamTask != null
                            ? await streamTask.ConfigureAwait(false)
                            : new StreamRun { Fallback = true };
                    }
                    catch
                    {
                        run = new StreamRun { Fallback = true };
                    }
                    finally
                    {
                        try
                        {
                            cts?.Dispose();
                        }
                        catch
                        {
                        }
                    }

                    if (!run.Fallback)
                    {
                        if (!string.IsNullOrWhiteSpace(run.Text))
                        {
                            await PlaceSpokenAsync(run.Action, run.Find, run.Which, run.Text!, selected).ConfigureAwait(false);
                            return;
                        }

                        string note = run.Note ?? AppConfig.DidNotCatch;
                        await Dispatcher.InvokeAsync(() => _recordPill?.ShowNote(note)).Task.ConfigureAwait(false);
                        return;
                    }

                    await SendAndInsertAsync(take, false, selected, box).ConfigureAwait(false);
                });
            }
        }
        catch
        {
        }
    }

    private void OnChunk(byte[] piece)
    {
        try
        {
            _chunks?.Enqueue(piece);
        }
        catch
        {
        }
    }

    private async System.Threading.Tasks.Task<StreamRun> StreamRunAsync(ConcurrentQueue<byte[]> queue, System.Threading.CancellationToken ct)
    {
        try
        {
            using var client = new StreamClient();
            await client.ConnectAsync(_deviceId, null, _boxText, ct).ConfigureAwait(false);
            while (true)
            {
                ct.ThrowIfCancellationRequested();
                if (queue.TryDequeue(out byte[]? piece))
                {
                    try
                    {
                        await client.SendChunkAsync(piece, ct).ConfigureAwait(false);
                    }
                    catch
                    {
                        client.Abort();
                        return new StreamRun { Fallback = true };
                    }
                }
                else if (!_listening)
                {
                    break;
                }
                else
                {
                    try
                    {
                        await System.Threading.Tasks.Task.Delay(20, ct).ConfigureAwait(false);
                    }
                    catch
                    {
                        break;
                    }
                }
            }

            return await client.FinishAsync(ct).ConfigureAwait(false);
        }
        catch
        {
            return new StreamRun { Fallback = true };
        }
    }

    private async System.Threading.Tasks.Task TypeTextAsync(string text)
    {
        try
        {
            bool typed = false;
            await Dispatcher.InvokeAsync(() =>
            {
                typed = new ClipboardInjector().InsertText(text);
                if (!typed)
                {
                    try
                    {
                        new ClipboardInjector().CopyText(text);
                    }
                    catch
                    {
                    }

                    _recordPill?.ShowNote(AppConfig.CopiedNote);
                }
                else
                {
                    EndRecordUi();
                }
            }).Task.ConfigureAwait(false);
        }
        catch
        {
            await Dispatcher.InvokeAsync(() => _recordPill?.ShowNote(AppConfig.TypeFailed)).Task.ConfigureAwait(false);
        }
    }

    private void OnLoudness(float level)
    {
        try
        {
            Dispatcher.BeginInvoke(() =>
            {
                if (_listening)
                {
                    _recordPill?.SetLoudness(level);
                }
            });
        }
        catch
        {
        }
    }

    private void CancelRecording()
    {
        try
        {
            if (!_listening)
            {
                return;
            }

            _listening = false;
            if (_mic != null)
            {
                _mic.ChunkReady -= OnChunk;
                _mic.Loudness -= OnLoudness;
                _mic.Stop();
                _mic.Dispose();
                _mic = null;
            }

            try
            {
                _streamCts?.Cancel();
            }
            catch
            {
            }

            _lastTake = null;
            EndRecordUi();
        }
        catch
        {
        }
    }

    private void EndRecordUi()
    {
        try
        {
            Dispatcher.InvokeAsync(() =>
            {
                try
                {
                    _recordPill?.StopAll();
                    _recordPill?.Hide();
                }
                catch
                {
                }

                if (_bubbleWasVisible)
                {
                    try
                    {
                        _bubble?.Show();
                    }
                    catch
                    {
                    }
                }
            });
        }
        catch
        {
        }
    }

    private void OnRetryExpired()
    {
        try
        {
            _lastTake = null;
            EndRecordUi();
        }
        catch
        {
        }
    }

    private void OnRetryClicked()
    {
        try
        {
            if (_listening)
            {
                return;
            }

            byte[]? take = _lastTake;
            _lastTake = null;
            if (take == null)
            {
                return;
            }

            _recordPill?.StartBusyDelay();
            _ = System.Threading.Tasks.Task.Run(() => SendAndInsertAsync(take, true, null, null));
        }
        catch
        {
        }
    }

    private async System.Threading.Tasks.Task SendAndInsertAsync(
        byte[] wav, bool isRetry, string? selected, string? boxText)
    {
        await Dispatcher.InvokeAsync(() => _recordPill?.ShowBusy()).Task.ConfigureAwait(false);
        VoiceResult result;
        try
        {
            using var client = new BackendClient();
            result = await client.SendProcessAsync(wav, _deviceId, boxText).ConfigureAwait(false);
            if (result.Text == null)
            {
                string note = result.FailNote ?? AppConfig.DidNotCatch;
                if (!isRetry && note == AppConfig.SendFailed)
                {
                    _lastTake = wav;
                    await Dispatcher.InvokeAsync(() => _recordPill?.ShowRetry(note)).Task.ConfigureAwait(false);
                }
                else
                {
                    _lastTake = null;
                    string noteText = isRetry ? AppConfig.FailedNote : note;
                    await Dispatcher.InvokeAsync(() => _recordPill?.ShowNote(noteText)).Task.ConfigureAwait(false);
                }

                return;
            }
        }
        catch
        {
            if (!isRetry)
            {
                _lastTake = wav;
                await Dispatcher.InvokeAsync(() => _recordPill?.ShowRetry(AppConfig.SendFailed)).Task.ConfigureAwait(false);
            }
            else
            {
                _lastTake = null;
                await Dispatcher.InvokeAsync(() => _recordPill?.ShowNote(AppConfig.FailedNote)).Task.ConfigureAwait(false);
            }

            return;
        }

        await PlaceSpokenAsync(result.Action, result.Find, result.Which, result.Text!, selected).ConfigureAwait(false);
    }

    private void CaptureBoxText()
    {
        _selectedText = null;
        _boxText = null;
        try
        {
            string? selected = Dispatcher.Invoke(() => Selection.Read());
            if (!string.IsNullOrEmpty(selected))
            {
                if (selected.Length > AppConfig.MaxSelectionChars)
                {
                    return;
                }

                _selectedText = selected;
                _boxText = selected;
                return;
            }

            string? previous = Dispatcher.Invoke(() => Selection.ReadPreviousWord());
            if (!string.IsNullOrWhiteSpace(previous))
            {
                _boxText = previous!.Trim();
            }
        }
        catch
        {
            _selectedText = null;
            _boxText = null;
        }
    }

    private async System.Threading.Tasks.Task PlaceSpokenAsync(
        string? action, string? find, int which, string text, string? selected)
    {
        if (string.IsNullOrEmpty(selected))
        {
            await TypeTextAsync(text).ConfigureAwait(false);
            return;
        }

        string done = text;
        try
        {
            if (!string.IsNullOrEmpty(find)
                && string.Equals(action, "replace", StringComparison.OrdinalIgnoreCase)
                && selected.Contains(find))
            {
                done = Selection.ReplaceNth(selected, find, text, which <= 0 ? 1 : which);
            }
        }
        catch
        {
            done = text;
        }

        try
        {
            bool ok = false;
            await Dispatcher.InvokeAsync(() =>
            {
                ok = Selection.Replace(done);
                if (!ok)
                {
                    _recordPill?.ShowNote(AppConfig.TypeFailed);
                }
                else
                {
                    EndRecordUi();
                }
            }).Task.ConfigureAwait(false);
        }
        catch
        {
            await Dispatcher.InvokeAsync(() => _recordPill?.ShowNote(AppConfig.TypeFailed)).Task.ConfigureAwait(false);
        }
    }

    private bool NeedsWelcome()
    {
        try
        {
            string url = Config.BackendOptions.Current.BackendUrl;
            if (IsLocalUrl(url))
            {
                return false;
            }

            return _auth == null || !_auth.HasSession();
        }
        catch
        {
            return false;
        }
    }

    private static bool IsLocalUrl(string? url)
    {
        try
        {
            if (string.IsNullOrWhiteSpace(url))
            {
                return true;
            }

            var uri = new Uri(url.Trim());
            string host = uri.Host.Trim().ToLowerInvariant();
            return host == "127.0.0.1" || host == "localhost" || host == "::1";
        }
        catch
        {
            return true;
        }
    }

    private void ShowWelcome()
    {
        try
        {
            if (_welcome == null)
            {
                _welcome = new WelcomeWindow();
                _welcome.SignInClicked += OnWelcomeSignIn;
                _welcome.Closed += (_, _) => _welcome = null;
            }

            _welcome.Show();
            _welcome.Activate();
        }
        catch
        {
        }
    }

    private void OnWelcomeSignIn()
    {
        try
        {
            var window = _welcome;
            var auth = _auth;
            if (window == null || auth == null)
            {
                return;
            }

            window.ShowBusy();
            window.SetBrowsing(true);
            _ = System.Threading.Tasks.Task.Run(async () =>
            {
                try
                {
                    var options = Config.BackendOptions.Current;
                    if (string.IsNullOrWhiteSpace(options.GoogleClientId))
                    {
                        await Dispatcher.InvokeAsync(() => { window.SetBrowsing(false); window.ShowNote(AppConfig.SignInFailed); }).Task.ConfigureAwait(false);
                        return;
                    }

                    var result = await GoogleSignIn.SignInAsync(options.GoogleClientId, options.ClientSecret).ConfigureAwait(false);
                    if (result.Cancelled)
                    {
                        await Dispatcher.InvokeAsync(() => { window.SetBrowsing(false); window.ShowNote(AppConfig.SignInCancelled); }).Task.ConfigureAwait(false);
                        return;
                    }

                    if (!result.Ok || string.IsNullOrEmpty(result.IdToken))
                    {
                        await Dispatcher.InvokeAsync(() => { window.SetBrowsing(false); window.ShowNote(AppConfig.SignInFailed); }).Task.ConfigureAwait(false);
                        return;
                    }

                    bool ok = await auth.SignInAsync(result.IdToken, _deviceId).ConfigureAwait(false);
                    if (!ok)
                    {
                        await Dispatcher.InvokeAsync(() => { window.SetBrowsing(false); window.ShowNote(AppConfig.SignInFailed); }).Task.ConfigureAwait(false);
                        return;
                    }

                    await Dispatcher.InvokeAsync(() =>
                    {
                        try
                        {
                            window.Close();
                        }
                        catch
                        {
                        }

                        _welcome = null;
                        if (FirstRunTip.ShouldShowSetup())
                        {
                            ShowSetup();
                        }
                        else
                        {
                            _bubble?.Show();
                            _bubble?.ShowNote(FirstRunTip.ShouldShow() ? AppConfig.FirstTipText : AppConfig.RunningNote);
                        }
                    }).Task.ConfigureAwait(false);
                }
                catch
                {
                    await Dispatcher.InvokeAsync(() => { window.SetBrowsing(false); window.ShowNote(AppConfig.SignInFailed); }).Task.ConfigureAwait(false);
                }
            });
        }
        catch
        {
        }
    }

    private void ShowSetup()
    {
        try
        {
            if (_setup == null)
            {
                _setup = new SetupWindow();
                _setup.DoneClicked += OnSetupDone;
                _setup.Closed += (_, _) => _setup = null;
            }

            _setup.Show();
            _setup.Activate();
        }
        catch
        {
        }
    }

    private void OnSetupDone()
    {
        try
        {
            var window = _setup;
            _setup = null;
            try
            {
                window?.Close();
            }
            catch
            {
            }

            _bubble?.Show();
            _bubble?.ShowNote(FirstRunTip.ShouldShow() ? AppConfig.FirstTipText : AppConfig.RunningNote);
        }
        catch
        {
        }
    }

    private void ShowAccount()
    {
        try
        {
            if (_account == null)
            {
                _account = new AccountWindow();
                _account.SignInClicked += OnAccountSignIn;
                _account.SignOutClicked += OnAccountSignOut;
                _account.CloseClicked += () =>
                {
                    try
                    {
                        _account?.Hide();
                    }
                    catch
                    {
                    }
                };
            }

            _account.Show();
            _account.Activate();
            _ = RefreshAccountAsync();
        }
        catch
        {
        }
    }

    private async System.Threading.Tasks.Task RefreshAccountAsync()
    {
        try
        {
            var auth = _auth;
            var window = _account;
            if (auth == null || window == null)
            {
                return;
            }

            if (!auth.HasSession())
            {
                await Dispatcher.InvokeAsync(() => window.ShowSignedOut()).Task.ConfigureAwait(false);
                return;
            }

            string? access = await auth.GetAccessTokenAsync().ConfigureAwait(false);
            if (string.IsNullOrEmpty(access))
            {
                await Dispatcher.InvokeAsync(() => window.ShowSignedOut()).Task.ConfigureAwait(false);
                return;
            }

            string? json;
            using (var client = new AuthClient())
            {
                json = await client.GetMeJsonAsync(access).ConfigureAwait(false);
            }

            if (string.IsNullOrEmpty(json))
            {
                await Dispatcher.InvokeAsync(() => window.ShowNote(AppConfig.AccountFailed)).Task.ConfigureAwait(false);
                return;
            }

            var view = MeModels.Parse(json);
            await Dispatcher.InvokeAsync(() => window.ShowAccount(view)).Task.ConfigureAwait(false);
        }
        catch
        {
        }
    }

    private void OnAccountSignIn()
    {
        try
        {
            var window = _account;
            var auth = _auth;
            if (window == null || auth == null)
            {
                return;
            }

            window.ShowBusy();
            _ = System.Threading.Tasks.Task.Run(async () =>
            {
                try
                {
                    var options = Config.BackendOptions.Current;
                    if (string.IsNullOrWhiteSpace(options.GoogleClientId))
                    {
                        await Dispatcher.InvokeAsync(() => window.ShowNote(AppConfig.SignInFailed)).Task.ConfigureAwait(false);
                        return;
                    }

                    var result = await GoogleSignIn.SignInAsync(options.GoogleClientId, options.ClientSecret).ConfigureAwait(false);
                    if (result.Cancelled)
                    {
                        await Dispatcher.InvokeAsync(() => window.ShowNote(AppConfig.SignInCancelled)).Task.ConfigureAwait(false);
                        return;
                    }

                    if (!result.Ok || string.IsNullOrEmpty(result.IdToken))
                    {
                        await Dispatcher.InvokeAsync(() => window.ShowNote(AppConfig.SignInFailed)).Task.ConfigureAwait(false);
                        return;
                    }

                    bool ok = await auth.SignInAsync(result.IdToken, _deviceId).ConfigureAwait(false);
                    if (!ok)
                    {
                        await Dispatcher.InvokeAsync(() => window.ShowNote(AppConfig.SignInFailed)).Task.ConfigureAwait(false);
                        return;
                    }

                    await RefreshAccountAsync().ConfigureAwait(false);
                }
                catch
                {
                    await Dispatcher.InvokeAsync(() => window.ShowNote(AppConfig.SignInFailed)).Task.ConfigureAwait(false);
                }
            });
        }
        catch
        {
        }
    }

    private void OnAccountSignOut()
    {
        try
        {
            var window = _account;
            var auth = _auth;
            if (window == null || auth == null)
            {
                return;
            }

            window.ShowBusy();
            _ = System.Threading.Tasks.Task.Run(async () =>
            {
                try
                {
                    await auth.SignOutAsync(_deviceId).ConfigureAwait(false);
                    await Dispatcher.InvokeAsync(() =>
                    {
                        window.ShowSignedOut();
                        window.ShowNote(AppConfig.SignedOutNote);
                    }).Task.ConfigureAwait(false);
                }
                catch
                {
                    await Dispatcher.InvokeAsync(() => window.ShowNote(AppConfig.SignInFailed)).Task.ConfigureAwait(false);
                }
            });
        }
        catch
        {
        }
    }
}
