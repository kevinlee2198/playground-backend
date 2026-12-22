package com.wilton.playground.configuration.api.exception;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import(GraphQLExceptionAdvice.class)
public class TestGraphQlExceptionAdviceConfiguration {}
