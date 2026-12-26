package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.graphql.autoconfigure.GraphQlProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IntrospectionProfileTest {

    @ParameterizedTest
    @CsvSource({"prod, false", "dev, true", "local, true"})
    void introspection_isOffInProductionOnly(String profile, boolean enabled) {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.profiles.active=" + profile)
                .run(context -> assertThat(Binder.get(context.getEnvironment())
                                .bindOrCreate("spring.graphql", GraphQlProperties.class)
                                .getSchema()
                                .getIntrospection()
                                .isEnabled())
                        .isEqualTo(enabled));
    }
}
