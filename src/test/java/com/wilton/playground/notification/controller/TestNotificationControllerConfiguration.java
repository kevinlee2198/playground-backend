package com.wilton.playground.notification.controller;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import(NotificationController.class)
public class TestNotificationControllerConfiguration {}
