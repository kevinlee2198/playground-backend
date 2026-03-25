package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;
import com.wilton.playground.common.core.UrlResolutionErrorCode;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.core.service.exception.UrlResolutionException;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class UrlResolutionServiceImpl implements UrlResolutionService {
    private static final Logger log = LoggerFactory.getLogger(UrlResolutionServiceImpl.class);

    private static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_REDIRECTS = 3;
    private static final int MAX_HEAD_BYTES = 100_000;
    private static final Duration OEMBED_CACHE_TTL = Duration.ofMinutes(5);

    private static final Set<String> TRACKING_PARAMS = Set.of(
            "utm_source",
            "utm_medium",
            "utm_campaign",
            "utm_term",
            "utm_content",
            "feature",
            "ref",
            "si",
            "fbclid",
            "gclid");

    private static final Map<String, MediaSource> DOMAIN_TO_SOURCE = Map.ofEntries(
            Map.entry("youtube.com", MediaSource.YOUTUBE),
            Map.entry("www.youtube.com", MediaSource.YOUTUBE),
            Map.entry("youtu.be", MediaSource.YOUTUBE),
            Map.entry("m.youtube.com", MediaSource.YOUTUBE),
            Map.entry("twitch.tv", MediaSource.TWITCH),
            Map.entry("www.twitch.tv", MediaSource.TWITCH),
            Map.entry("hudl.com", MediaSource.HUDL),
            Map.entry("www.hudl.com", MediaSource.HUDL),
            Map.entry("vimeo.com", MediaSource.VIMEO),
            Map.entry("www.vimeo.com", MediaSource.VIMEO),
            Map.entry("player.vimeo.com", MediaSource.VIMEO),
            Map.entry("tiktok.com", MediaSource.TIKTOK),
            Map.entry("www.tiktok.com", MediaSource.TIKTOK),
            Map.entry("instagram.com", MediaSource.INSTAGRAM),
            Map.entry("www.instagram.com", MediaSource.INSTAGRAM));

    private static final Map<MediaSource, String> OEMBED_ENDPOINTS = Map.of(
            MediaSource.YOUTUBE, "https://www.youtube.com/oembed?url=%s&format=json",
            MediaSource.VIMEO, "https://vimeo.com/api/oembed.json?url=%s",
            MediaSource.TIKTOK, "https://www.tiktok.com/oembed?url=%s");

    private static final Pattern YOUTUBE_VIDEO_ID_PATTERN =
            Pattern.compile("(?:v=|/embed/|/v/|youtu\\.be/|/shorts/)([a-zA-Z0-9_-]{11})");

    private static final Pattern EMBED_SRC_PATTERN = Pattern.compile("src=\"([^\"]+)\"");

    private static final Pattern OG_TITLE_PATTERN =
            Pattern.compile("<meta[^>]*property=\"og:title\"[^>]*content=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern OG_DESCRIPTION_PATTERN =
            Pattern.compile("<meta[^>]*property=\"og:description\"[^>]*content=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern OG_IMAGE_PATTERN =
            Pattern.compile("<meta[^>]*property=\"og:image\"[^>]*content=\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);

    // Alternate patterns where content comes before property
    private static final Pattern OG_TITLE_PATTERN_ALT =
            Pattern.compile("<meta[^>]*content=\"([^\"]*)\"[^>]*property=\"og:title\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern OG_DESCRIPTION_PATTERN_ALT =
            Pattern.compile("<meta[^>]*content=\"([^\"]*)\"[^>]*property=\"og:description\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern OG_IMAGE_PATTERN_ALT =
            Pattern.compile("<meta[^>]*content=\"([^\"]*)\"[^>]*property=\"og:image\"", Pattern.CASE_INSENSITIVE);

    private final RestClient restClient;
    private final String instagramAppToken;

    private final ConcurrentHashMap<String, CachedOEmbedResult> oEmbedCache = new ConcurrentHashMap<>();

    @Autowired
    public UrlResolutionServiceImpl(
            RestClient.Builder restClientBuilder,
            @Value("${playground.media.instagram.app-token:}") String instagramAppToken) {
        DnsResolver dnsResolver = new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) throws UnknownHostException {
                InetAddress[] addresses = InetAddress.getAllByName(host);
                for (InetAddress addr : addresses) {
                    validateNotPrivateIp(addr);
                }
                return addresses;
            }

            @Override
            public String resolveCanonicalHostname(String host) throws UnknownHostException {
                return host;
            }
        };

        SSLContext sslContext;
        try {
            sslContext = SSLContext.getDefault();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("Failed to obtain default SSLContext", e);
        }

        var connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofSeconds(2))
                .setSocketTimeout(Timeout.ofSeconds(3))
                .build();

        var connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(dnsResolver)
                .setTlsSocketStrategy(new DefaultClientTlsStrategy(sslContext))
                .setDefaultConnectionConfig(connectionConfig)
                .build();

        var httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .disableRedirectHandling()
                .build();

        var requestFactory = new HttpComponentsClientHttpRequestFactory(httpClient);

        this.restClient = restClientBuilder
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT, "PlaygroundBot/1.0")
                .build();
        this.instagramAppToken = instagramAppToken;
        if (instagramAppToken == null || instagramAppToken.isBlank()) {
            log.warn("Instagram App Token not configured. Instagram oEmbed will fall back to OpenGraph extraction. "
                    + "Set playground.media.instagram.app-token to enable rich embeds.");
        }
    }

    @Override
    public void validateUrl(String url) {
        validateScheme(url);
        resolveAndValidateIp(parseUri(url).getHost());
    }

    @Override
    public UrlResolutionResult resolve(String rawUrl) {
        validateUrlLength(rawUrl);
        validateScheme(rawUrl);

        String normalizedUrl = normalizeUrl(rawUrl);

        resolveAndValidateIp(parseUri(normalizedUrl).getHost());

        String finalUrl = followRedirects(normalizedUrl);
        URI finalUri = parseUri(finalUrl);

        MediaSource source = detectProvider(finalUri.getHost());
        MediaType type = detectType(source);

        OEmbedData oEmbed = fetchOEmbedData(source, finalUrl);
        if (oEmbed == null) {
            oEmbed = fetchOpenGraphData(finalUrl);
        }
        if (oEmbed == null) {
            oEmbed = OEmbedData.EMPTY;
        }

        return new UrlResolutionResult(
                type,
                source,
                finalUrl,
                oEmbed.title,
                oEmbed.description,
                oEmbed.thumbnailUrl,
                oEmbed.embedUrl,
                oEmbed.embedWidth,
                oEmbed.embedHeight);
    }

    void validateUrlLength(String url) {
        if (url.length() > MAX_URL_LENGTH) {
            throw new UrlResolutionException(
                    "URL exceeds maximum length of " + MAX_URL_LENGTH + " characters",
                    UrlResolutionErrorCode.UNSUPPORTED_FORMAT);
        }
    }

    void validateScheme(String url) {
        URI uri = parseUri(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new UrlResolutionException("Only HTTPS URLs are allowed", UrlResolutionErrorCode.INVALID_SCHEME);
        }
    }

    String normalizeUrl(String url) {
        URI uri = parseUri(url);
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new UrlResolutionException("URL has no hostname", UrlResolutionErrorCode.UNSUPPORTED_FORMAT);
        }
        String path = uri.getPath() != null ? uri.getPath() : "";

        // Normalize www prefix for known providers
        host = normalizeHost(host);

        // Extract canonical ID for YouTube
        if (isYouTubeDomain(host)) {
            String videoId = extractYouTubeVideoId(url);
            if (videoId != null) {
                return "https://www.youtube.com/watch?v=" + videoId;
            }
        }

        // Strip tracking params, sort remaining params, and omit fragment
        String query = buildNormalizedQuery(uri.getQuery());

        StringBuilder sb = new StringBuilder();
        sb.append("https://").append(host);
        if (uri.getPort() != -1 && uri.getPort() != 443) {
            sb.append(':').append(uri.getPort());
        }
        sb.append(path);
        if (query != null && !query.isEmpty()) {
            sb.append('?').append(query);
        }

        return sb.toString();
    }

    private String normalizeHost(String host) {
        String lower = host.toLowerCase();
        if (lower.equals("youtube.com")) {
            return "www.youtube.com";
        }
        return lower;
    }

    private boolean isYouTubeDomain(String host) {
        return host != null
                && (host.equals("www.youtube.com")
                        || host.equals("youtube.com")
                        || host.equals("youtu.be")
                        || host.equals("m.youtube.com"));
    }

    String extractYouTubeVideoId(String url) {
        Matcher matcher = YOUTUBE_VIDEO_ID_PATTERN.matcher(url);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    private String buildNormalizedQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return null;
        }

        String[] pairs = rawQuery.split("&");
        List<String> filteredPairs = new ArrayList<>();
        for (String pair : pairs) {
            String key = pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair;
            if (!TRACKING_PARAMS.contains(key.toLowerCase())
                    && !key.toLowerCase().startsWith("utm_")) {
                filteredPairs.add(pair);
            }
        }

        Collections.sort(filteredPairs);
        return filteredPairs.isEmpty() ? null : String.join("&", filteredPairs);
    }

    private URI parseUri(String url) {
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            throw new UrlResolutionException(
                    "Invalid URL format: " + e.getMessage(), UrlResolutionErrorCode.UNSUPPORTED_FORMAT);
        }
    }

    void resolveAndValidateIp(String hostname) {
        if (hostname == null || hostname.isEmpty()) {
            throw new UrlResolutionException("URL has no hostname", UrlResolutionErrorCode.UNREACHABLE);
        }

        try {
            InetAddress[] addresses = InetAddress.getAllByName(hostname);
            for (InetAddress address : addresses) {
                validateNotPrivateIp(address);
            }
        } catch (UnknownHostException e) {
            throw new UrlResolutionException(
                    "DNS resolution failed for " + hostname, UrlResolutionErrorCode.UNREACHABLE);
        }
    }

    void validateNotPrivateIp(InetAddress address) {
        if (address.isLoopbackAddress()
                || address.isSiteLocalAddress()
                || address.isLinkLocalAddress()
                || address.isAnyLocalAddress()
                || address.isMulticastAddress()
                || isCarrierGradeNat(address)
                || isBenchmarkOrReserved(address)) {
            throw new UrlResolutionException(
                    "URL resolves to a private/reserved IP address", UrlResolutionErrorCode.SSRF_BLOCKED);
        }

        // IPv4-mapped IPv6 (::ffff:x.x.x.x): validate the embedded IPv4 address too
        if (address instanceof Inet6Address inet6) {
            byte[] ipv4Bytes = extractMappedIpv4(inet6);
            if (ipv4Bytes != null) {
                try {
                    validateNotPrivateIp(InetAddress.getByAddress(ipv4Bytes));
                } catch (UnknownHostException e) {
                    // Cannot happen with a 4-byte array
                    log.warn("Unexpected error extracting IPv4-mapped address from IPv6", e);
                }
            }
        }
    }

    /**
     * Returns the embedded IPv4 bytes if the given IPv6 address is an IPv4-mapped address
     * (::ffff:x.x.x.x), or null otherwise.
     */
    private static byte[] extractMappedIpv4(Inet6Address inet6) {
        byte[] bytes = inet6.getAddress();
        // Bytes 0-9 must be 0, bytes 10-11 must be 0xFF
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                return null;
            }
        }
        if ((bytes[10] & 0xFF) != 0xFF || (bytes[11] & 0xFF) != 0xFF) {
            return null;
        }
        return new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]};
    }

    private boolean isCarrierGradeNat(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            // 100.64.0.0/10
            return first == 100 && (second >= 64 && second <= 127);
        }
        return false;
    }

    private boolean isBenchmarkOrReserved(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (bytes.length != 4) {
            return false;
        }
        int first = bytes[0] & 0xFF;
        int second = bytes[1] & 0xFF;
        int third = bytes[2] & 0xFF;

        // 198.18.0.0/15 — benchmark testing (RFC 2544), also used by Tailscale
        if (first == 198 && (second == 18 || second == 19)) {
            return true;
        }
        // 192.0.0.0/24 — IETF protocol assignments
        if (first == 192 && second == 0 && third == 0) {
            return true;
        }
        // 192.0.2.0/24 — TEST-NET-1
        if (first == 192 && second == 0 && third == 2) {
            return true;
        }
        // 198.51.100.0/24 — TEST-NET-2
        if (first == 198 && second == 51 && third == 100) {
            return true;
        }
        // 203.0.113.0/24 — TEST-NET-3
        if (first == 203 && second == 0 && third == 113) {
            return true;
        }
        // 240.0.0.0/4 — reserved for future use
        return first >= 240;
    }

    private String followRedirects(String url) {
        String currentUrl = url;

        for (int hop = 0; hop < MAX_REDIRECTS; hop++) {
            try {
                var response = restClient.head().uri(currentUrl).exchange((_, clientResponse) -> {
                    HttpStatusCode status = clientResponse.getStatusCode();
                    if (status.is3xxRedirection()) {
                        String location = clientResponse.getHeaders().getFirst(HttpHeaders.LOCATION);
                        return new RedirectResult(true, location);
                    }
                    return new RedirectResult(false, null);
                });

                if (!response.isRedirect() || response.location() == null) {
                    return currentUrl;
                }

                String newUrl = response.location();
                if (!newUrl.startsWith("http")) {
                    newUrl = URI.create(currentUrl).resolve(newUrl).toString();
                }

                validateScheme(newUrl);
                parseUri(newUrl); // validate URL format
                currentUrl = newUrl;
            } catch (UrlResolutionException e) {
                throw e;
            } catch (Exception e) {
                if (e.getCause() instanceof SocketTimeoutException || e.getCause() instanceof ConnectTimeoutException) {
                    throw new UrlResolutionException(
                            "Request timed out for " + currentUrl, UrlResolutionErrorCode.TIMEOUT);
                }
                throw new UrlResolutionException(
                        "Failed to follow redirect for " + currentUrl + ": " + e.getMessage(),
                        UrlResolutionErrorCode.UNREACHABLE);
            }
        }

        log.warn("Redirect chain exceeded {} hops for URL: {}", MAX_REDIRECTS, url);
        return currentUrl;
    }

    @Override
    public MediaSource detectProvider(String host) {
        if (host == null) {
            return MediaSource.CUSTOM_URL;
        }
        String lowerHost = host.toLowerCase();
        return DOMAIN_TO_SOURCE.getOrDefault(lowerHost, MediaSource.CUSTOM_URL);
    }

    private MediaType detectType(MediaSource source) {
        return switch (source) {
            case YOUTUBE, TWITCH, VIMEO, TIKTOK, INSTAGRAM, HUDL -> MediaType.VIDEO;
            case CUSTOM_URL, UPLOAD -> MediaType.LINK;
        };
    }

    private OEmbedData fetchOEmbedData(MediaSource source, String url) {
        CachedOEmbedResult cached = oEmbedCache.get(url);
        if (cached != null && cached.expiresAt.isAfter(Instant.now())) {
            return cached.data;
        }

        if (source == MediaSource.INSTAGRAM) {
            return fetchInstagramOEmbed(url);
        }

        String oEmbedEndpointTemplate = OEMBED_ENDPOINTS.get(source);
        if (oEmbedEndpointTemplate == null) {
            return null;
        }

        String encodedUrl = URLEncoder.encode(URI.create(url).toASCIIString(), StandardCharsets.UTF_8);
        String oEmbedUrl = String.format(oEmbedEndpointTemplate, encodedUrl);

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> oEmbedResponse =
                    restClient.get().uri(URI.create(oEmbedUrl)).retrieve().body(Map.class);

            if (oEmbedResponse == null) {
                log.warn("oEmbed returned null for URL: {}", url);
                return null;
            }

            OEmbedData data = parseOEmbedResponse(oEmbedResponse);
            oEmbedCache.put(url, new CachedOEmbedResult(data, Instant.now().plus(OEMBED_CACHE_TTL)));
            return data;
        } catch (Exception e) {
            log.warn("oEmbed fetch failed for {} (source: {})", url, source, e);
            return null;
        }
    }

    private OEmbedData fetchInstagramOEmbed(String url) {
        if (instagramAppToken == null || instagramAppToken.isBlank()) {
            return null;
        }

        String encodedUrl = URLEncoder.encode(URI.create(url).toASCIIString(), StandardCharsets.UTF_8);
        String oEmbedUrl = String.format(
                "https://graph.facebook.com/v18.0/instagram_oembed?url=%s&access_token=%s",
                encodedUrl, instagramAppToken);

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> oEmbedResponse =
                    restClient.get().uri(URI.create(oEmbedUrl)).retrieve().body(Map.class);

            if (oEmbedResponse == null) {
                return null;
            }

            OEmbedData data = parseOEmbedResponse(oEmbedResponse);
            oEmbedCache.put(url, new CachedOEmbedResult(data, Instant.now().plus(OEMBED_CACHE_TTL)));
            return data;
        } catch (Exception e) {
            log.warn("Instagram oEmbed fetch failed for {}", url, e);
            return null;
        }
    }

    private OEmbedData parseOEmbedResponse(Map<String, Object> response) {
        String title = getStringField(response, "title");
        String thumbnailUrl = getStringField(response, "thumbnail_url");
        String html = getStringField(response, "html");
        Integer width = getIntegerField(response, "width");
        Integer height = getIntegerField(response, "height");

        String embedUrl = null;
        if (html != null) {
            Matcher matcher = EMBED_SRC_PATTERN.matcher(html);
            if (matcher.find()) {
                embedUrl = matcher.group(1);
            }
        }

        return new OEmbedData(title, null, thumbnailUrl, embedUrl, width, height);
    }

    private OEmbedData fetchOpenGraphData(String url) {
        try {
            String htmlHead = restClient
                    .get()
                    .uri(url)
                    .header(HttpHeaders.ACCEPT, "text/html")
                    .exchange((_, response) -> {
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            return null;
                        }
                        return readHeadSection(response);
                    });

            if (htmlHead == null || htmlHead.isEmpty()) {
                return null;
            }

            String ogTitle = extractMeta(htmlHead, OG_TITLE_PATTERN, OG_TITLE_PATTERN_ALT);
            String ogDescription = extractMeta(htmlHead, OG_DESCRIPTION_PATTERN, OG_DESCRIPTION_PATTERN_ALT);
            String ogImage = extractMeta(htmlHead, OG_IMAGE_PATTERN, OG_IMAGE_PATTERN_ALT);

            if (ogTitle == null && ogDescription == null && ogImage == null) {
                return null;
            }

            return new OEmbedData(ogTitle, ogDescription, ogImage, null, null, null);
        } catch (UrlResolutionException e) {
            throw e;
        } catch (Exception e) {
            log.warn("OpenGraph extraction failed for {}", url, e);
            return null;
        }
    }

    private String readHeadSection(ClientHttpResponse response) throws IOException {
        byte[] buffer = new byte[MAX_HEAD_BYTES];
        int totalRead = 0;
        var inputStream = response.getBody();
        while (totalRead < MAX_HEAD_BYTES) {
            int read = inputStream.read(buffer, totalRead, MAX_HEAD_BYTES - totalRead);
            if (read == -1) {
                break;
            }
            totalRead += read;
        }

        String content = new String(buffer, 0, totalRead, StandardCharsets.UTF_8);
        int headEnd = content.toLowerCase().indexOf("</head>");
        if (headEnd >= 0) {
            return content.substring(0, headEnd);
        }
        return content;
    }

    private String extractMeta(String html, Pattern primary, Pattern alternate) {
        Matcher matcher = primary.matcher(html);
        if (matcher.find()) {
            return unescapeHtml(matcher.group(1));
        }
        matcher = alternate.matcher(html);
        if (matcher.find()) {
            return unescapeHtml(matcher.group(1));
        }
        return null;
    }

    private String unescapeHtml(String value) {
        if (value == null) {
            return null;
        }
        return value.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'");
    }

    private String getStringField(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return val != null ? val.toString() : null;
    }

    private Integer getIntegerField(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val instanceof Number number) {
            return number.intValue();
        }
        return null;
    }

    private record RedirectResult(boolean isRedirect, String location) {}

    private record OEmbedData(
            String title,
            String description,
            String thumbnailUrl,
            String embedUrl,
            Integer embedWidth,
            Integer embedHeight) {
        static final OEmbedData EMPTY = new OEmbedData(null, null, null, null, null, null);
    }

    private record CachedOEmbedResult(OEmbedData data, Instant expiresAt) {}
}
