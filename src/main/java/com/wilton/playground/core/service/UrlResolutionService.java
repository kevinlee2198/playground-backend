package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.service.dto.UrlResolutionResult;

public interface UrlResolutionService {
    UrlResolutionResult resolve(String rawUrl);

    MediaSource detectProvider(String host);
}
