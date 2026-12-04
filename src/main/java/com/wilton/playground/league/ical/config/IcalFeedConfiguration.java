package com.wilton.playground.league.ical.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({IcalProperties.class, ApiBaseUrlProperties.class})
public class IcalFeedConfiguration {}
