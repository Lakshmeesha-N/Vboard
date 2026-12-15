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
    private HotkeyPopup? _popup;
    private BubbleWindow? _bubble;
    private IHotkey? _hotkey;
    private IRecorder? _mic;
    private bool _listening;
    private string _deviceId = System.Guid.NewGuid().ToString("N");
    private ConcurrentQueue<byte[]>? _chunks;
    private System.Threading.Tasks.Task<StreamRun>? _streamTask;
    private System.Threading.CancellationTokenSource? _streamCts;
    private byte[]? _lastTake;

    private void OnStartup(object sender, System.Windows.StartupEventArgs e)
    {
        try
        {
            _tray = new TrayIcon();
            _tray.SettingsClicked += () => System.Windows.MessageBox.Show(AppConfig.SettingsSoon, "Vboard");
            _tray.SignOutClicked += () => System.Windows.MessageBox.Show(AppConfig.NotSignedIn, "Vboard");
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
                _popup?.Close();
                _bubble?.Close();
                _tray?.Dispose();
                Shutdown();
            };

            _popup = new HotkeyPopup();
            _popup.ShowText(FirstRunTip.ShouldShow() ? AppConfig.FirstTipText : AppConfig.RunningNote);
            _popup.RetryClicked += OnRetryClicked;
            _tray.TestClicked += () => _popup?.ShowText(AppConfig.ListeningNote);
            // Step 1 no-focus test shell only: opens at start, no clicks wired yet.
            _bubble = new BubbleWindow();
            var area = System.Windows.SystemParameters.WorkArea;
            _bubble.Left = area.Right - _bubble.Width;
            _bubble.Top = area.Bottom - _bubble.Height;
            _bubble.Show();
            _hotkey = new WindowsHotkey();
            if (!_hotkey.Start())
            {
                _popup.ShowText(AppConfig.HotkeyInUse);
            }
            else
            {
                _hotkey.Pressed += OnHotkeyPressed;
            }
        }
        catch
        {
            System.Windows.MessageBox.Show("Could not start Vboard.", "Vboard");
            Shutdown();
        }
    }

    private void OnHotkeyPressed()
    {
        try
        {
            if (!_listening)
            {
                var mic = new NAudioRecorder();
                if (!mic.Start())
                {
                    mic.Dispose();
                    _popup?.ShowText(AppConfig.MicFailed);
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
                _listening = true;
                _popup?.ShowRecording();
                _streamTask = System.Threading.Tasks.Task.Run(() => StreamRunAsync(queue, cts.Token));
            }
            else
            {
                _listening = false;
                byte[]? wav = null;
                if (_mic != null)
                {
                    _mic.ChunkReady -= OnChunk;
                    _mic.Loudness -= OnLoudness;
                    wav = _mic.Stop();
                    _mic.Dispose();
                    _mic = null;
                }

                _popup?.HideRecording();
                if (wav == null)
                {
                    try
                    {
                        _streamCts?.Cancel();
                    }
                    catch
                    {
                    }

                    _popup?.ShowText(AppConfig.TooShort);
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
                            await TypeTextAsync(run.Text!).ConfigureAwait(false);
                            return;
                        }

                        await Dispatcher.InvokeAsync(() => _popup?.ShowText(run.Note ?? AppConfig.DidNotCatch)).Task.ConfigureAwait(false);
                        return;
                    }

                    await SendAndInsertAsync(take, false).ConfigureAwait(false);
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
            await client.ConnectAsync(_deviceId, null, ct).ConfigureAwait(false);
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
                _popup?.HideRecording();
                typed = new ClipboardInjector().InsertText(text);
                if (!typed)
                {
                    _popup?.ShowText(AppConfig.TypeFailed);
                }
            }).Task.ConfigureAwait(false);
        }
        catch
        {
            await Dispatcher.InvokeAsync(() => _popup?.ShowText(AppConfig.TypeFailed)).Task.ConfigureAwait(false);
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
                    _popup?.SetLoudness(level);
                }
            });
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

            _popup?.HideRecording();
            _ = System.Threading.Tasks.Task.Run(() => SendAndInsertAsync(take, true));
        }
        catch
        {
        }
    }

    private async System.Threading.Tasks.Task SendAndInsertAsync(byte[] wav, bool isRetry)
    {
        string? text;
        try
        {
            using var client = new BackendClient();
            var result = await client.SendProcessAsync(wav, _deviceId).ConfigureAwait(false);
            text = result.Text;
            if (text == null)
            {
                string note = result.FailNote ?? AppConfig.DidNotCatch;
                if (!isRetry && note == AppConfig.SendFailed)
                {
                    _lastTake = wav;
                    await Dispatcher.InvokeAsync(() => _popup?.ShowRetry()).Task.ConfigureAwait(false);
                }
                else
                {
                    _lastTake = null;
                    await Dispatcher.InvokeAsync(() => _popup?.ShowText(isRetry ? AppConfig.FailedNote : note)).Task.ConfigureAwait(false);
                }

                return;
            }
        }
        catch
        {
            if (!isRetry)
            {
                _lastTake = wav;
                await Dispatcher.InvokeAsync(() => _popup?.ShowRetry()).Task.ConfigureAwait(false);
            }
            else
            {
                _lastTake = null;
                await Dispatcher.InvokeAsync(() => _popup?.ShowText(AppConfig.FailedNote)).Task.ConfigureAwait(false);
            }

            return;
        }

        await TypeTextAsync(text).ConfigureAwait(false);
    }
}
