package com.wilton.playground.configuration.graphql;

import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.execution.ClassNameTypeResolver;

@Configuration
public class ResultUnionTypeResolverConfiguration {

    private static final String DTO_SUFFIX = "GraphQLDto";

    @Bean
    public GraphQlSourceBuilderCustomizer defaultTypeResolverCustomizer() {
        ClassNameTypeResolver resolver = new ClassNameTypeResolver();
        resolver.setClassNameExtractor(clazz -> stripSuffix(clazz.getSimpleName(), DTO_SUFFIX));
        return builder -> builder.defaultTypeResolver(resolver);
    }

    private static String stripSuffix(String name, String suffix) {
        return name.endsWith(suffix) ? name.substring(0, name.length() - suffix.length()) : name;
    }
}
