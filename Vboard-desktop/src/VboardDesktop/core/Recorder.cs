using System;
using System.IO;
using NAudio.Wave;

namespace VboardDesktop.Core;

/// <summary>Mic sound into memory. Loudness is 0..1, never the sound itself.</summary>
internal interface IRecorder : IDisposable
{
    event Action<float>? Loudness;

    event Action<byte[]>? ChunkReady;

    bool IsRecording { get; }

    bool Start();

    byte[]? Stop();
}

/// <summary>16 kHz mono 16-bit PCM via NAudio. RAM only, WAV built on stop.</summary>
internal sealed class NAudioRecorder : IRecorder
{
    private readonly object _gate = new();
    private WaveInEvent? _waveIn;
    private MemoryStream? _pcm;
    private bool _disposed;

    public event Action<float>? Loudness;

    public event Action<byte[]>? ChunkReady;

    public bool IsRecording => _waveIn != null;

    public bool Start()
    {
        if (_waveIn != null)
        {
            return true;
        }

        try
        {
            _pcm = new MemoryStream();
            _waveIn = new WaveInEvent
            {
                WaveFormat = new WaveFormat(Config.AppConfig.SampleRate, 16, 1),
                BufferMilliseconds = Config.AppConfig.ChunkMs,
            };
            _waveIn.DataAvailable += OnData;
            _waveIn.StartRecording();
            return true;
        }
        catch
        {
            Cleanup();
            return false;
        }
    }

    public byte[]? Stop()
    {
        WaveInEvent? waveIn;
        MemoryStream? pcm;
        lock (_gate)
        {
            waveIn = _waveIn;
            pcm = _pcm;
            _waveIn = null;
            _pcm = null;
        }

        if (waveIn == null || pcm == null)
        {
            return null;
        }

        try
        {
            waveIn.StopRecording();
        }
        catch
        {
        }

        waveIn.Dispose();

        byte[] raw;
        lock (_gate)
        {
            raw = pcm.ToArray();
        }

        pcm.Dispose();

        double seconds = (double)raw.Length / Config.AppConfig.BytesPerSecond;
        if (seconds < Config.AppConfig.MinSeconds)
        {
            return null;
        }

        return BuildWav(raw);
    }

    public void Dispose()
    {
        if (_disposed)
        {
            return;
        }

        _disposed = true;
        Stop();
    }

    private void OnData(object? sender, WaveInEventArgs e)
    {
        int count = e.BytesRecorded;
        if (count <= 0)
        {
            return;
        }

        byte[] chunk = new byte[count];
        try
        {
            Buffer.BlockCopy(e.Buffer, 0, chunk, 0, count);
        }
        catch
        {
            return;
        }

        float peak = 0;
        for (int i = 0; i + 1 < count; i += 2)
        {
            short sample = (short)(chunk[i] | (chunk[i + 1] << 8));
            float hit = System.Math.Abs(sample / 32768f);
            if (hit > peak)
            {
                peak = hit;
            }
        }

        lock (_gate)
        {
            try
            {
                _pcm?.Write(chunk, 0, count);
            }
            catch
            {
            }
        }

        ChunkReady?.Invoke(chunk);
        Loudness?.Invoke(peak);
    }

    private void Cleanup()
    {
        lock (_gate)
        {
            try
            {
                _waveIn?.Dispose();
            }
            catch
            {
            }

            _waveIn = null;
            try
            {
                _pcm?.Dispose();
            }
            catch
            {
            }

            _pcm = null;
        }
    }

    private static byte[] BuildWav(byte[] raw)
    {
        using var wav = new MemoryStream();
        using (var writer = new BinaryWriter(wav, System.Text.Encoding.ASCII, true))
        {
            writer.Write("RIFF".ToCharArray());
            writer.Write(36 + raw.Length);
            writer.Write("WAVE".ToCharArray());
            writer.Write("fmt ".ToCharArray());
            writer.Write(16);
            writer.Write((short)1);
            writer.Write((short)1);
            writer.Write(Config.AppConfig.SampleRate);
            writer.Write(Config.AppConfig.BytesPerSecond);
            writer.Write((short)2);
            writer.Write((short)16);
            writer.Write("data".ToCharArray());
            writer.Write(raw.Length);
            writer.Write(raw);
        }

        return wav.ToArray();
    }
}
