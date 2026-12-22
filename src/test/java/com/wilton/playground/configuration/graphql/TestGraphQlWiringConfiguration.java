package com.wilton.playground.configuration.graphql;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import({GraphQLConfig.class, ResultUnionTypeResolverConfiguration.class})
public class TestGraphQlWiringConfiguration {}
