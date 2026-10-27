package com.wilton.playground.configuration.graphql;

import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.execution.ClassNameTypeResolver;

/**
 * Resolves every union and interface that has no explicit resolver in {@link GraphQLConfig} by Java class name: a
 * class named {@code <SchemaType>} or {@code <SchemaType>GraphQLDto} (or a subclass of one) resolves to the schema
 * type {@code <SchemaType>}. A new union, {@code Error} implementer (or one of a future {@code Owner} interface)
 * therefore needs no registration as long as its class follows that naming.
 */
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
