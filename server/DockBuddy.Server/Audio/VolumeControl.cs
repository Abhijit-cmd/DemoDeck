using System.Runtime.InteropServices;

namespace DockBuddy.Server.Audio;

public interface IVolumeControl
{
    float GetLevel();           // 0..100
    void SetLevel(float level); // 0..100
    bool GetMute();
    void SetMute(bool mute);
}

/// <summary>Master volume (or, for the microphone, input level and mute) via Core Audio COM (IAudioEndpointVolume).</summary>
public sealed class WindowsVolumeControl : IVolumeControl
{
    private readonly bool _microphone;

    public WindowsVolumeControl(bool microphone = false) => _microphone = microphone;

    [ComImport, Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioEndpointVolume
    {
        [PreserveSig] int RegisterControlChangeNotify(IntPtr notify);
        [PreserveSig] int UnregisterControlChangeNotify(IntPtr notify);
        [PreserveSig] int GetChannelCount(out uint count);
        [PreserveSig] int SetMasterVolumeLevel(float levelDb, ref Guid eventContext);
        [PreserveSig] int SetMasterVolumeLevelScalar(float level, ref Guid eventContext);
        [PreserveSig] int GetMasterVolumeLevel(out float levelDb);
        [PreserveSig] int GetMasterVolumeLevelScalar(out float level);
        [PreserveSig] int SetChannelVolumeLevel(uint channel, float levelDb, ref Guid eventContext);
        [PreserveSig] int SetChannelVolumeLevelScalar(uint channel, float level, ref Guid eventContext);
        [PreserveSig] int GetChannelVolumeLevel(uint channel, out float levelDb);
        [PreserveSig] int GetChannelVolumeLevelScalar(uint channel, out float level);
        [PreserveSig] int SetMute([MarshalAs(UnmanagedType.Bool)] bool mute, ref Guid eventContext);
        [PreserveSig] int GetMute([MarshalAs(UnmanagedType.Bool)] out bool mute);
    }

    private IAudioEndpointVolume Endpoint() => CoreAudioEndpoint.Activate<IAudioEndpointVolume>(_microphone);

    private static Guid _ctx = Guid.Empty;

    public float GetLevel()
    {
        Marshal.ThrowExceptionForHR(Endpoint().GetMasterVolumeLevelScalar(out var v));
        return v * 100f;
    }

    public void SetLevel(float level)
    {
        level = Math.Clamp(level, 0f, 100f) / 100f;
        Marshal.ThrowExceptionForHR(Endpoint().SetMasterVolumeLevelScalar(level, ref _ctx));
    }

    public bool GetMute()
    {
        Marshal.ThrowExceptionForHR(Endpoint().GetMute(out var m));
        return m;
    }

    public void SetMute(bool mute) => Marshal.ThrowExceptionForHR(Endpoint().SetMute(mute, ref _ctx));
}

/// <summary>In-memory stand-in used by --dev mode on non-Windows hosts.</summary>
public sealed class FakeVolumeControl : IVolumeControl
{
    private float _level = 50;
    private bool _mute;
    public float GetLevel() => _level;
    public void SetLevel(float level) => _level = Math.Clamp(level, 0, 100);
    public bool GetMute() => _mute;
    public void SetMute(bool mute) => _mute = mute;
}
