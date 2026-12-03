using System.Runtime.InteropServices;

namespace DockBuddy.Server.Audio;

/// <summary>Activates Core Audio interfaces on the default multimedia endpoint.</summary>
internal static class CoreAudioEndpoint
{
    // Both consumers must use the same imported class, since the COM runtime can reuse its managed wrapper.
    [ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")]
    private class MMDeviceEnumeratorComObject { }

    [ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDeviceEnumerator
    {
        [PreserveSig] int EnumAudioEndpoints(int dataFlow, int stateMask, out IntPtr devices);
        [PreserveSig] int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice device);
    }

    [ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDevice
    {
        [PreserveSig] int Activate(ref Guid iid, int clsCtx, IntPtr activationParams,
            [MarshalAs(UnmanagedType.IUnknown)] out object iface);
    }

    internal static T Activate<T>(bool microphone = false) where T : class
    {
        var enumerator = (IMMDeviceEnumerator)new MMDeviceEnumeratorComObject();
        var dataFlow = microphone ? 1 : 0; // capture or render
        Marshal.ThrowExceptionForHR(enumerator.GetDefaultAudioEndpoint(dataFlow, 1 /* multimedia */, out var device));
        var iid = typeof(T).GUID;
        Marshal.ThrowExceptionForHR(device.Activate(ref iid, 23 /* CLSCTX_ALL */, IntPtr.Zero, out var endpoint));
        return (T)endpoint;
    }
}
