package com.wilton.playground.core.controller;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import(GameController.class)
public class TestGameControllerConfiguration {}
