package com.wilton.playground.user.service.impl;

import com.wilton.playground.user.config.HiddenUserProperties;
import com.wilton.playground.user.service.PersonDisplay;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import(PersonDisplayImpl.class)
public class TestPersonDisplayConfiguration {

    public static PersonDisplay personDisplayWithKey(String key) {
        return new PersonDisplayImpl(new HiddenUserProperties(key));
    }
}
