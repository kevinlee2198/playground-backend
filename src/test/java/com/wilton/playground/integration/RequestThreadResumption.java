package com.wilton.playground.integration;

import graphql.execution.ResultPath;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters;
import graphql.schema.DataFetcher;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
class RequestThreadResumption {

    private static final Predicate<ResultPath> NONE = path -> false;

    private static volatile Predicate<ResultPath> completedFirst = NONE;

    static void resumingOnTheRequestThread(Runnable call) {
        completingFirst(path -> path.getLevel() == 1, call);
    }

    static void completingFirst(Predicate<ResultPath> fields, Runnable call) {
        completedFirst = fields;
        try {
            call.run();
        } finally {
            completedFirst = NONE;
        }
    }

    @Bean
    Instrumentation fieldsCompletedBeforeExecutionResumes() {
        return new Instrumentation() {
            @Override
            public DataFetcher<?> instrumentDataFetcher(
                    DataFetcher<?> dataFetcher,
                    InstrumentationFieldFetchParameters parameters,
                    InstrumentationState state) {
                if (!completedFirst.test(parameters.getExecutionStepInfo().getPath())) {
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
