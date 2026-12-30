package com.wilton.playground.user.service.impl;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import(PersonDisplayImpl.class)
public class TestPersonDisplayConfiguration {}
