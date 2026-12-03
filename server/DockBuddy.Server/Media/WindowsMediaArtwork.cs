using System.Runtime.Versioning;
using System.Security.Cryptography;
using Windows.Graphics.Imaging;
using Windows.Media.Control;
using Windows.Storage.Streams;

namespace DockBuddy.Server.Media;

/// <summary>Prepares small, content-addressed JPEGs from the thumbnails exposed by Windows media sessions.</summary>
[SupportedOSPlatform("windows10.0.19041.0")]
internal sealed class WindowsMediaArtwork
{
    private const int MaxSourceBytes = 4 * 1024 * 1024;
    private const int MaxSourcePixels = 16_000_000;
    private const int MaxArtworkBytes = 256 * 1024;
    private const int MaxArtworkEdge = 384;
    private const int MaxCachedImages = 12;
    private const int RefreshIntervalMs = 5_000;

    private readonly Dictionary<string, byte[]> _images = new(StringComparer.Ordinal);
    private readonly Queue<string> _order = new();
    private readonly SemaphoreSlim _prepare = new(1, 1);
    private (string App, string Title, string Artist, string Album, int Track)? _lastTrack;
    private string? _lastId;
    private long _refreshAt;

    public byte[]? Get(string id)
    {
        lock (_images) return _images.GetValueOrDefault(id);
    }

    public async Task<string?> ResolveIdAsync(string appId, GlobalSystemMediaTransportControlsSessionMediaProperties? properties)
    {
        if (properties == null) return null;

        using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(1));
        try
        {
            await _prepare.WaitAsync(deadline.Token);
            try
            {
                if (properties.Thumbnail is not { } thumbnail) return null;

                var track = (appId, properties.Title, properties.Artist, properties.AlbumTitle, properties.TrackNumber);
                var now = Environment.TickCount64;
                if (_lastTrack is { } previous && track == previous && now < _refreshAt) return _lastId;

                _lastTrack = track;
                _lastId = null;
                _refreshAt = now + RefreshIntervalMs;

                var bytes = await EncodeThumbnailAsync(thumbnail, deadline.Token);
                if (bytes == null) return null;

                var id = Convert.ToHexString(SHA256.HashData(bytes));
                lock (_images)
                {
                    if (_images.TryAdd(id, bytes))
                    {
                        _order.Enqueue(id);
                        if (_order.Count > MaxCachedImages) _images.Remove(_order.Dequeue());
                    }
                }

                _lastId = id;
                return id;
            }
            finally { _prepare.Release(); }
        }
        catch (Exception)
        {
            // Artwork is optional. Session metadata and playback controls still work if it cannot be read.
            return null;
        }
    }

    private static async Task<byte[]?> EncodeThumbnailAsync(IRandomAccessStreamReference thumbnail, CancellationToken token)
    {
        using var source = await thumbnail.OpenReadAsync().AsTask(token);
        if (source.Size is 0 or > MaxSourceBytes) return null;

        var decoder = await BitmapDecoder.CreateAsync(source).AsTask(token);
        var width = decoder.PixelWidth;
        var height = decoder.PixelHeight;
        if (width == 0 || height == 0 || (ulong)width * height > MaxSourcePixels) return null;

        var scale = Math.Min(1d, MaxArtworkEdge / (double)Math.Max(width, height));
        var transform = new BitmapTransform
        {
            ScaledWidth = Math.Max(1u, (uint)Math.Round(width * scale)),
            ScaledHeight = Math.Max(1u, (uint)Math.Round(height * scale)),
            InterpolationMode = BitmapInterpolationMode.Fant
        };

        var pixels = await decoder.GetPixelDataAsync(BitmapPixelFormat.Bgra8, BitmapAlphaMode.Ignore, transform,
            ExifOrientationMode.IgnoreExifOrientation, ColorManagementMode.ColorManageToSRgb).AsTask(token);

        using var jpeg = new InMemoryRandomAccessStream();
        var encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.JpegEncoderId, jpeg).AsTask(token);
        encoder.SetPixelData(BitmapPixelFormat.Bgra8, BitmapAlphaMode.Ignore,
            transform.ScaledWidth, transform.ScaledHeight, 96, 96, pixels.DetachPixelData());
        await encoder.FlushAsync().AsTask(token);
        if (jpeg.Size is 0 or > MaxArtworkBytes) return null;

        using var reader = new DataReader(jpeg.GetInputStreamAt(0));
        var size = (uint)jpeg.Size;
        if (await reader.LoadAsync(size).AsTask(token) != size) return null;
        var bytes = new byte[size];
        reader.ReadBytes(bytes);
        return bytes;
    }
}
