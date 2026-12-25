package com.wilton.playground.configuration;

import dev.cerbos.sdk.CerbosBlockingClient;
import dev.cerbos.sdk.CerbosClientBuilder;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class CerbosConfiguration {
    private final String cerbosTargetUrl;
    private final Duration timeout;

    @Autowired
    CerbosConfiguration(
            @Value("${playground.cerbos.server.url}") String cerbosTargetUrl,
            @Value("${playground.cerbos.server.timeout:1s}") Duration timeout) {
        this.cerbosTargetUrl = cerbosTargetUrl;
        this.timeout = timeout;
    }

    @Bean
    public CerbosBlockingClient cerbosBlockingClient() throws CerbosClientBuilder.InvalidClientConfigurationException {
        return new CerbosClientBuilder(cerbosTargetUrl)
                .withPlaintext()
                .withTimeout(timeout)
                .buildBlockingClient();
    }
}
