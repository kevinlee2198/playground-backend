package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;
import com.wilton.playground.common.core.UrlResolutionErrorCode;
import com.wilton.playground.core.service.UrlResolutionService;
import com.wilton.playground.core.service.dto.UrlResolutionResult;
import com.wilton.playground.core.service.exception.UrlResolutionException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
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
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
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
        URI uri = parseUri(url);
        resolveAndValidateIp(uri.getHost());
    }

    @Override
    public UrlResolutionResult resolve(String rawUrl) {
        validateUrlLength(rawUrl);
        validateScheme(rawUrl);

        String normalizedUrl = normalizeUrl(rawUrl);

        URI uri = parseUri(normalizedUrl);
        InetAddress resolvedIp = resolveAndValidateIp(uri.getHost());

        String finalUrl = followRedirects(normalizedUrl, uri, resolvedIp);
        URI finalUri = parseUri(finalUrl);

        MediaSource source = detectProvider(finalUri.getHost());
        MediaType type = detectType(source);

        OEmbedData oEmbedData = fetchOEmbedData(source, finalUrl);
        if (oEmbedData == null) {
            oEmbedData = fetchOpenGraphData(finalUrl, finalUri, resolvedIp);
        }

        return new UrlResolutionResult(
                type,
                source,
                finalUrl,
                oEmbedData != null ? oEmbedData.title : null,
                oEmbedData != null ? oEmbedData.description : null,
                oEmbedData != null ? oEmbedData.thumbnailUrl : null,
                oEmbedData != null ? oEmbedData.embedUrl : null,
                oEmbedData != null ? oEmbedData.embedWidth : null,
                oEmbedData != null ? oEmbedData.embedHeight : null);
    }

    void validateUrlLength(String url) {
        if (url.length() > MAX_URL_LENGTH) {
            throw new UrlResolutionException(
                    "URL exceeds maximum length of " + MAX_URL_LENGTH + " characters",
                    UrlResolutionErrorCode.UNSUPPORTED_FORMAT);
        }
    }

    void validateScheme(String url) {
        if (!url.toLowerCase().startsWith("https://")) {
            throw new UrlResolutionException("Only HTTPS URLs are allowed", UrlResolutionErrorCode.INVALID_SCHEME);
        }
    }

    String normalizeUrl(String url) {
        URI uri = parseUri(url);
        String host = uri.getHost();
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
        if (host == null) {
            return "";
        }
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

    InetAddress resolveAndValidateIp(String hostname) {
        if (hostname == null || hostname.isEmpty()) {
            throw new UrlResolutionException("URL has no hostname", UrlResolutionErrorCode.UNREACHABLE);
        }

        try {
            InetAddress address = InetAddress.getByName(hostname);
            validateNotPrivateIp(address);
            return address;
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
                || isCarrierGradeNat(address)) {
            throw new UrlResolutionException(
                    "URL resolves to a private/reserved IP address", UrlResolutionErrorCode.SSRF_BLOCKED);
        }
    }

    private boolean isCarrierGradeNat(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            // 100.64.0.0/10
            if (first == 100 && (second >= 64 && second <= 127)) {
                return true;
            }
        }
        return false;
    }

    private String followRedirects(String url, URI uri, InetAddress resolvedIp) {
        String currentUrl = url;

        for (int hop = 0; hop < MAX_REDIRECTS; hop++) {
            try {
                String host = uri.getHost();
                String path = uri.getRawPath() != null ? uri.getRawPath() : "/";
                String query = uri.getRawQuery();
                String pinnedUri = "https://" + resolvedIp.getHostAddress() + path + (query != null ? "?" + query : "");
                var response = restClient
                        .head()
                        .uri(pinnedUri)
                        .header(HttpHeaders.HOST, host)
                        .exchange((request, clientResponse) -> {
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
                // Resolve relative redirects
                if (!newUrl.startsWith("http")) {
                    newUrl = URI.create(currentUrl).resolve(newUrl).toString();
                }

                validateScheme(newUrl);
                URI newUri = parseUri(newUrl);
                resolvedIp = resolveAndValidateIp(newUri.getHost());
                uri = newUri;
                currentUrl = newUrl;
            } catch (UrlResolutionException e) {
                throw e;
            } catch (Exception e) {
                if (e.getCause() instanceof java.net.SocketTimeoutException
                        || e.getCause() instanceof java.net.http.HttpTimeoutException) {
                    throw new UrlResolutionException(
                            "Request timed out for " + currentUrl, UrlResolutionErrorCode.TIMEOUT);
                }
                throw new UrlResolutionException(
                        "Failed to follow redirect for " + currentUrl + ": " + e.getMessage(),
                        UrlResolutionErrorCode.UNREACHABLE);
            }
        }

        return currentUrl;
    }

    MediaSource detectProvider(String host) {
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

        String oEmbedUrl = String.format(oEmbedEndpointTemplate, URI.create(url).toASCIIString());

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> oEmbedResponse =
                    restClient.get().uri(oEmbedUrl).retrieve().body(Map.class);

            if (oEmbedResponse == null) {
                log.warn("oEmbed returned null for URL: {}", url);
                return null;
            }

            OEmbedData data = parseOEmbedResponse(oEmbedResponse);
            oEmbedCache.put(url, new CachedOEmbedResult(data, Instant.now().plus(OEMBED_CACHE_TTL)));
            return data;
        } catch (Exception e) {
            log.warn("oEmbed fetch failed for {} (source: {}): {}", url, source, e.getMessage());
            return null;
        }
    }

    private OEmbedData fetchInstagramOEmbed(String url) {
        if (instagramAppToken == null || instagramAppToken.isBlank()) {
            return null;
        }

        String oEmbedUrl = String.format(
                "https://graph.facebook.com/v18.0/instagram_oembed?url=%s&access_token=%s",
                URI.create(url).toASCIIString(), instagramAppToken);

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> oEmbedResponse =
                    restClient.get().uri(oEmbedUrl).retrieve().body(Map.class);

            if (oEmbedResponse == null) {
                return null;
            }

            OEmbedData data = parseOEmbedResponse(oEmbedResponse);
            oEmbedCache.put(url, new CachedOEmbedResult(data, Instant.now().plus(OEMBED_CACHE_TTL)));
            return data;
        } catch (Exception e) {
            log.warn("Instagram oEmbed fetch failed for {}: {}", url, e.getMessage());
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

    private OEmbedData fetchOpenGraphData(String url, URI uri, InetAddress resolvedIp) {
        try {
            String host = uri.getHost();
            String path = uri.getRawPath() != null ? uri.getRawPath() : "/";
            String query = uri.getRawQuery();
            String pinnedUri = "https://" + resolvedIp.getHostAddress() + path + (query != null ? "?" + query : "");
            String htmlHead = restClient
                    .get()
                    .uri(pinnedUri)
                    .header(HttpHeaders.HOST, host)
                    .header(HttpHeaders.ACCEPT, "text/html")
                    .exchange((request, response) -> {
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
        } catch (Exception e) {
            log.warn("OpenGraph extraction failed for {}: {}", url, e.getMessage());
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

        String content = new String(buffer, 0, totalRead, java.nio.charset.StandardCharsets.UTF_8);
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
            Integer embedHeight) {}

    private record CachedOEmbedResult(OEmbedData data, Instant expiresAt) {}
}
