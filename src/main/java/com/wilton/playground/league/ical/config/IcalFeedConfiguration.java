package com.wilton.playground.league.ical.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

// @ConfigurationPropertiesScan in PlaygroundConfigurationPropertiesScan only scans its own package.
@Configuration
@EnableConfigurationProperties({IcalProperties.class, ApiBaseUrlProperties.class})
public class IcalFeedConfiguration {}
