package com.wilton.playground.user.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(HiddenUserProperties.class)
public class HiddenUserConfiguration {}
