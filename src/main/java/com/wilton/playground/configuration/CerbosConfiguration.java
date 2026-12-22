package com.wilton.playground.configuration;

import dev.cerbos.sdk.CerbosBlockingClient;
import dev.cerbos.sdk.CerbosClientBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class CerbosConfiguration {
    private final String cerbosTargetUrl;

    @Autowired
    CerbosConfiguration(@Value("${playground.cerbos.server.url}") String cerbosTargetUrl) {
        this.cerbosTargetUrl = cerbosTargetUrl;
    }

    @Bean
    public CerbosBlockingClient cerbosBlockingClient() throws CerbosClientBuilder.InvalidClientConfigurationException {
        return new CerbosClientBuilder(cerbosTargetUrl).withPlaintext().buildBlockingClient();
    }
}
