using System.Net;
using System.Text.RegularExpressions;
using SkiaSharp;

namespace WorkspaceHub;

/// <summary>Looks for a website's own icon. Runs only when asked to.</summary>
public static partial class SiteIcon
{
    const int Most = 4_000_000;

    static readonly HttpClient Web = new(new HttpClientHandler { AutomaticDecompression = DecompressionMethods.All })
    {
        Timeout = TimeSpan.FromSeconds(12), DefaultRequestHeaders = { { "User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) WorkspaceHub" } },
    };

    /// <summary>The best icon the site offers, or null.</summary>
    public static async Task<SKBitmap?> Find(string address)
    {
        var site = new Uri(address);
        List<Uri> places = [];
        if (await Get(site) is var (page, at) && page != null)
        {
            site = at;
            places = Links(System.Text.Encoding.UTF8.GetString(page), site);
        }
        places.Add(new(site, "/apple-touch-icon.png"));
        places.Add(new(site, "/favicon.ico"));
        SKBitmap? best = null;
        foreach (var place in places.Distinct().Take(8))
        {
            if ((await Get(place)).Data is not { } bytes) continue;
            using var data = SKData.CreateCopy(bytes);
            if (Logo.Read(data) is not { } icon) continue;
            if (best == null || icon.Width > best.Width) { best?.Dispose(); best = icon; } else icon.Dispose();
            if (best.Width >= 120) break;
        }
        return best;
    }

    static async Task<(byte[]? Data, Uri At)> Get(Uri from)
    {
        if (from.Scheme is not ("http" or "https")) return (null, from);
        try
        {
            using var answer = await Web.GetAsync(from, HttpCompletionOption.ResponseHeadersRead);
            if (!answer.IsSuccessStatusCode) return (null, from);
            using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(12));
            await using var stream = await answer.Content.ReadAsStreamAsync(limit.Token);
            using var kept = new MemoryStream();
            var part = new byte[65536];
            for (int got; (got = await stream.ReadAsync(part, limit.Token)) > 0;)
            {
                kept.Write(part, 0, got);
                if (kept.Length > Most) return (null, from);
            }
            return (kept.ToArray(), answer.RequestMessage?.RequestUri ?? from);
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or IOException or OperationCanceledException) { return (null, from); }
    }

    /// <summary>The icons a page names, largest first. Drawings in SVG are left out, since they can't be read here.</summary>
    public static List<Uri> Links(string page, Uri site)
    {
        var found = new List<(Uri Place, int Size)>();
        foreach (Match tag in LinkTag().Matches(page))
        {
            string? Part(string name) => Regex.Match(tag.Value, $@"\b{name}\s*=\s*(?:""([^""]*)""|'([^']*)'|([^\s>]+))", RegexOptions.IgnoreCase) is { Success: true } m
                ? WebUtility.HtmlDecode(m.Groups[1].Value + m.Groups[2].Value + m.Groups[3].Value) : null;
            var kind = Part("rel")?.ToLowerInvariant() ?? "";
            if (!kind.Contains("icon") || kind.Contains("mask") || Part("href") is not { } to || to.Contains(".svg", StringComparison.OrdinalIgnoreCase)) continue;
            if (!Uri.TryCreate(site, to, out var place)) continue;
            var size = Regex.Match(Part("sizes") ?? "", @"\d+") is { Success: true } n && int.TryParse(n.Value, out var s) ? s : kind.Contains("apple") ? 180 : 32;
            found.Add((place, size));
        }
        return [.. found.OrderByDescending(f => f.Size).Select(f => f.Place)];
    }

    [GeneratedRegex(@"<link\b[^>]*>", RegexOptions.IgnoreCase)] private static partial Regex LinkTag();
}
