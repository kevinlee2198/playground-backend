package com.wilton.playground.integration;

import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters;
import graphql.schema.DataFetcher;
import java.util.concurrent.CompletableFuture;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
class RequestThreadResumption {

    private static volatile boolean active;

    static void resumingOnTheRequestThread(Runnable call) {
        active = true;
        try {
            call.run();
        } finally {
            active = false;
        }
    }

    @Bean
    Instrumentation rootFieldsCompletedBeforeExecutionResumes() {
        return new Instrumentation() {
            @Override
            public DataFetcher<?> instrumentDataFetcher(
                    DataFetcher<?> dataFetcher,
                    InstrumentationFieldFetchParameters parameters,
                    InstrumentationState state) {
                if (!active || parameters.getExecutionStepInfo().getPath().getLevel() != 1) {
                    return dataFetcher;
                }
                return environment -> {
                    Object value = dataFetcher.get(environment);
                    if (value instanceof CompletableFuture<?> future) {
                        future.join();
                    }
                    return value;
                };
            }
        };
    }
}
