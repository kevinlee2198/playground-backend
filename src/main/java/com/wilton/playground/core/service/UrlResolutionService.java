package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.service.dto.UrlResolutionResult;

public interface UrlResolutionService {
    UrlResolutionResult resolve(String rawUrl);

    /**
     * Lightweight SSRF re-validation: checks that the URL uses the {@code https} scheme and that
     * its hostname resolves to a public (non-private) IP address. Does not follow redirects or
     * fetch oEmbed/OpenGraph data. Call this from any code path that accepts a URL that was not
     * freshly returned by {@link #resolve(String)}.
     *
     * @param url the URL to validate
     * @throws com.wilton.playground.core.service.exception.UrlResolutionException if the scheme is
     *         not {@code https} or the hostname resolves to a private/reserved IP
     */
    void validateUrl(String url);

    /**
     * Detects the {@link MediaSource} for a given hostname by matching against known provider
     * domains (YouTube, Twitch, Vimeo, etc.). Returns {@link MediaSource#CUSTOM_URL} if no
     * known provider matches.
     *
     * @param host the hostname to check (e.g., "www.youtube.com"), or null
     * @return the detected {@link MediaSource}
     */
    MediaSource detectProvider(String host);
}
