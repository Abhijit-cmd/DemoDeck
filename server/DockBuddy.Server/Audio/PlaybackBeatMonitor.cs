using System.Buffers.Binary;
using System.Diagnostics;
using System.Runtime.InteropServices;

namespace DockBuddy.Server.Audio;

/// <summary>Reads the default render mix while a deck is requesting beat timing.</summary>
internal sealed class PlaybackBeatMonitor : IDisposable
{
    private const int SharedMode = 0;
    private const uint Loopback = 0x00020000;
    private const uint Discontinuity = 1;
    private const uint Silent = 2;
    private const uint TimestampError = 4;
    private const int BufferDuration = 1_000_000; // 100 ms in 100 ns units
    private static readonly TimeSpan ListenerTimeout = TimeSpan.FromSeconds(8);

    private readonly object gate = new();
    private readonly ManualResetEvent shutdown = new(false);
    private readonly BeatDetector detector = new();
    private Thread? worker;
    private long lastRead;
    private bool disposed;

    internal BeatTiming Read()
    {
        if (!OperatingSystem.IsWindowsVersionAtLeast(10)) return default;

        lock (gate)
        {
            if (disposed) return default;
            lastRead = Stopwatch.GetTimestamp();
            if (worker is null) StartWorker();
            return detector.Read(lastRead);
        }
    }

    private void StartWorker()
    {
        worker = new Thread(CaptureLoop) { IsBackground = true, Name = "DemoDeck playback beats" };
        worker.SetApartmentState(ApartmentState.MTA);
        worker.Start();
    }

    private bool HasListener()
    {
        lock (gate) return !disposed && Stopwatch.GetElapsedTime(lastRead) < ListenerTimeout;
    }

    private void CaptureLoop()
    {
        try
        {
            while (HasListener())
            {
                try
                {
                    CaptureEndpoint();
                }
                catch (Exception error) when (error is COMException or NotSupportedException or InvalidCastException)
                {
                    // The endpoint may disappear or be unavailable during a device switch.
                }
                finally
                {
                    lock (gate) detector.Reset();
                }

                if (HasListener()) shutdown.WaitOne(1000);
            }
        }
        finally
        {
            lock (gate)
            {
                worker = null;
                // A read can extend the lease just as the previous capture is stopping.
                if (!disposed && Stopwatch.GetElapsedTime(lastRead) < ListenerTimeout) StartWorker();
            }
        }
    }

    private void CaptureEndpoint()
    {
        var audio = CoreAudioEndpoint.Activate<IAudioClient>();
        IAudioCaptureClient? capture = null;
        var mixFormat = IntPtr.Zero;
        var started = false;
        try
        {
            Marshal.ThrowExceptionForHR(audio.GetMixFormat(out mixFormat));
            var format = SampleFormat.Read(mixFormat);
            Marshal.ThrowExceptionForHR(audio.Initialize(SharedMode, Loopback, BufferDuration, 0, mixFormat, IntPtr.Zero));
            Marshal.ThrowExceptionForHR(audio.GetBufferSize(out var capacity));

            var captureId = typeof(IAudioCaptureClient).GUID;
            Marshal.ThrowExceptionForHR(audio.GetService(ref captureId, out var service));
            capture = (IAudioCaptureClient)service;

            var mono = new float[checked((int)capacity)];
            Marshal.ThrowExceptionForHR(audio.Start());
            started = true;
            var lastSignal = Stopwatch.GetTimestamp();
            while (HasListener())
            {
                Marshal.ThrowExceptionForHR(capture.GetNextPacketSize(out var packet));
                while (packet != 0)
                {
                    if (ReadPacket(capture, format, mono)) lastSignal = Stopwatch.GetTimestamp();
                    Marshal.ThrowExceptionForHR(capture.GetNextPacketSize(out packet));
                }

                // A default-device switch can leave the old endpoint open but silent.
                if (Stopwatch.GetElapsedTime(lastSignal) > TimeSpan.FromSeconds(4)) return;
                shutdown.WaitOne(10);
            }
        }
        finally
        {
            if (started) audio.Stop();
            if (capture is not null) Marshal.ReleaseComObject(capture);
            if (mixFormat != IntPtr.Zero) Marshal.FreeCoTaskMem(mixFormat);
            Marshal.ReleaseComObject(audio);
        }
    }

    private bool ReadPacket(IAudioCaptureClient capture, SampleFormat format, float[] mono)
    {
        Marshal.ThrowExceptionForHR(capture.GetBuffer(out var source, out var frames, out var flags, out _, out var qpc));
        if (frames == 0) return false;

        var end = Stopwatch.GetTimestamp();
        bool audible;
        try
        {
            if (frames > mono.Length) throw new NotSupportedException("The playback packet exceeds the endpoint buffer.");
            var samples = mono.AsSpan(0, (int)frames);
            audible = (flags & Silent) == 0 && source != IntPtr.Zero && format.Convert(source, samples);
            if ((flags & Silent) != 0 || source == IntPtr.Zero) samples.Clear();
        }
        finally
        {
            Marshal.ThrowExceptionForHR(capture.ReleaseBuffer(frames));
        }

        if (qpc != 0 && (flags & TimestampError) == 0)
        {
            // WASAPI returns the first frame's performance counter in 100 ns units.
            var measured = (long)((qpc / 10_000_000d + frames / (double)format.SampleRate) * Stopwatch.Frequency);
            if (Math.Abs(measured - end) < Stopwatch.Frequency) end = Math.Min(end, measured);
        }

        lock (gate)
        {
            if ((flags & Discontinuity) != 0) detector.Reset();
            detector.AddSamples(mono.AsSpan(0, (int)frames), format.SampleRate, end);
        }

        return audible;
    }

    public void Dispose()
    {
        Thread? active;
        lock (gate)
        {
            if (disposed) return;
            disposed = true;
            active = worker;
            shutdown.Set();
        }

        active?.Join();
        shutdown.Dispose();
    }

    private readonly record struct SampleFormat(int SampleRate, int Channels, int FrameBytes, int SampleBytes, bool Float)
    {
        private static readonly Guid PcmSubtype = new("00000001-0000-0010-8000-00AA00389B71");
        private static readonly Guid FloatSubtype = new("00000003-0000-0010-8000-00AA00389B71");

        internal static SampleFormat Read(IntPtr format)
        {
            var tag = (ushort)Marshal.ReadInt16(format, 0);
            var channels = (ushort)Marshal.ReadInt16(format, 2);
            var rate = Marshal.ReadInt32(format, 4);
            var frameBytes = (ushort)Marshal.ReadInt16(format, 12);
            var bits = (ushort)Marshal.ReadInt16(format, 14);
            if (tag == 0xfffe && Marshal.ReadInt16(format, 16) >= 22)
            {
                var subtype = Marshal.PtrToStructure<Guid>(IntPtr.Add(format, 24));
                if (subtype == PcmSubtype) tag = 1;
                if (subtype == FloatSubtype) tag = 3;
            }

            var supported = (tag == 3 && bits == 32) || (tag == 1 && bits is 8 or 16 or 24 or 32);
            if (!supported || rate <= 0 || channels == 0 || frameBytes < channels * (bits / 8))
                throw new NotSupportedException("The playback endpoint has an unsupported audio format.");

            return new SampleFormat(rate, channels, frameBytes, bits / 8, tag == 3);
        }

        internal unsafe bool Convert(IntPtr source, Span<float> mono)
        {
            var bytes = new ReadOnlySpan<byte>(source.ToPointer(), checked(mono.Length * FrameBytes));
            var audible = false;
            for (var i = 0; i < mono.Length; i++)
            {
                var sum = 0f;
                var frame = bytes.Slice(i * FrameBytes, FrameBytes);
                for (var channel = 0; channel < Channels; channel++)
                {
                    var sample = Decode(frame.Slice(channel * SampleBytes, SampleBytes));
                    if (float.IsFinite(sample)) sum += Math.Clamp(sample, -1f, 1f);
                }

                mono[i] = sum / Channels;
                audible |= Math.Abs(mono[i]) > 0.0001f;
            }

            return audible;
        }

        private float Decode(ReadOnlySpan<byte> sample)
        {
            if (Float) return BitConverter.Int32BitsToSingle(BinaryPrimitives.ReadInt32LittleEndian(sample));
            return SampleBytes switch
            {
                1 => (sample[0] - 128) / 128f,
                2 => BinaryPrimitives.ReadInt16LittleEndian(sample) / 32768f,
                3 => (sample[0] | sample[1] << 8 | (sbyte)sample[2] << 16) / 8388608f,
                _ => BinaryPrimitives.ReadInt32LittleEndian(sample) / 2147483648f
            };
        }
    }

    // Preserve the native method order, including the slots used only by other capture modes.
    [ComImport, Guid("1CB9AD4C-DBFA-4C32-B178-C2F568A703B2"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioClient
    {
        [PreserveSig] int Initialize(int shareMode, uint streamFlags, long bufferDuration, long periodicity,
            IntPtr format, IntPtr session);
        [PreserveSig] int GetBufferSize(out uint frames);
        [PreserveSig] int GetStreamLatency(out long latency);
        [PreserveSig] int GetCurrentPadding(out uint frames);
        [PreserveSig] int IsFormatSupported(int shareMode, IntPtr format, out IntPtr closest);
        [PreserveSig] int GetMixFormat(out IntPtr format);
        [PreserveSig] int GetDevicePeriod(out long defaultPeriod, out long minimumPeriod);
        [PreserveSig] int Start();
        [PreserveSig] int Stop();
        [PreserveSig] int Reset();
        [PreserveSig] int SetEventHandle(IntPtr handle);
        [PreserveSig] int GetService(ref Guid iid, [MarshalAs(UnmanagedType.IUnknown)] out object service);
    }

    [ComImport, Guid("C8ADBD64-E71E-48A0-A4DE-185C395CD317"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioCaptureClient
    {
        [PreserveSig] int GetBuffer(out IntPtr data, out uint frames, out uint flags, out ulong devicePosition,
            out ulong qpcPosition);
        [PreserveSig] int ReleaseBuffer(uint frames);
        [PreserveSig] int GetNextPacketSize(out uint frames);
    }
}
