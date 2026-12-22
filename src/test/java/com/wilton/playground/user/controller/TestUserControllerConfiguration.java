package com.wilton.playground.user.controller;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import(UserController.class)
public class TestUserControllerConfiguration {}
