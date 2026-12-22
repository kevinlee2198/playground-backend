package com.wilton.playground.user.config;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import(HiddenUserConfiguration.class)
public class TestHiddenUserConfiguration {}
