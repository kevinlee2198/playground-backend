package com.wilton.playground.configuration.properties;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class PlaygroundSecurityPropertiesTest {

    private static final String PROPERTY = "playground.security.client-id";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(SecurityPropertiesConfiguration.class);

    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    void aDeployedProfileWithoutTheClient_doesNotStart(String profile) {
        withProfile(profile)
                .run(context -> assertThat(context)
                        .getFailure()
                        .rootCause()
                        .hasMessageContaining("playground.security")
                        .hasMessageContaining("clientId"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    void aDeployedProfileWithABlankClient_doesNotStart(String profile) {
        withProfile(profile)
                .withPropertyValues(PROPERTY + "= ")
                .run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    void aDeployedProfileWithTheClient_starts(String profile) {
        withProfile(profile)
                .withPropertyValues(PROPERTY + "=some-client")
                .run(context -> assertThat(context.getBean(PlaygroundSecurityProperties.class)
                                .clientId())
                        .isEqualTo("some-client"));
    }

    @Test
    void theLocalProfile_bringsItsOwnClient() {
        withProfile("local")
                .run(context -> assertThat(context.getBean(PlaygroundSecurityProperties.class)
                                .clientId())
                        .isEqualTo("playground-web-client"));
    }

    private ApplicationContextRunner withProfile(String profile) {
        return runner.withPropertyValues("spring.profiles.active=" + profile);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PlaygroundSecurityProperties.class)
    static class SecurityPropertiesConfiguration {}
}
