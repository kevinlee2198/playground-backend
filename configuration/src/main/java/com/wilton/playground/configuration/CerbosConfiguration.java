package com.wilton.playground.configuration;

import dev.cerbos.sdk.CerbosBlockingClient;
import dev.cerbos.sdk.CerbosClientBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CerbosConfiguration {
    @Value("${abac.cerbos.server.url}")
    private String cerbosTargetUrl;
    @Bean
    public CerbosBlockingClient cerbosBlockingClient() throws CerbosClientBuilder.InvalidClientConfigurationException {
        return new CerbosClientBuilder(cerbosTargetUrl)
                .withPlaintext()
                .buildBlockingClient();
    }
}
