package com.wilton.playground.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;

@Component
@ConfigurationProperties(prefix = "playground")
public class PlaygroundConfigurationProperties {
    private final CorsConfiguration cors = new CorsConfiguration();
    private final ResourceStorageProperties storage = new ResourceStorageProperties();

    public CorsConfiguration getCors() {
        return cors;
    }

    public ResourceStorageProperties getStorage() {
        return storage;
    }
}
