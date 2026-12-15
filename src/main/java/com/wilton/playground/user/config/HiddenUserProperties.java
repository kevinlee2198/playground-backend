package com.wilton.playground.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "playground.hidden-user")
public record HiddenUserProperties(String handleHmacKey) {

    @Override
    public String toString() {
        return "HiddenUserProperties[handleHmacKey=<redacted>]";
    }
}
