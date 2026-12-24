package com.wilton.playground.integration.errors;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import({ProbeController.class, ProbeStep.class, ProbeTransaction.class})
public class ProbeConfiguration {

    public static final String MARKER = "leaked-marker";
}
