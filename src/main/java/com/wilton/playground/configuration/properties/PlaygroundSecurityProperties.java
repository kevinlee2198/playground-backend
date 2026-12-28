package com.wilton.playground.configuration.properties;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "playground.security")
public record PlaygroundSecurityProperties(@NotBlank String clientId) {}
