package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import graphql.ErrorType;
import graphql.introspection.IntrospectionQueryBuilder;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.web.bind.annotation.RestController;

@GraphQlTest(QueryDepthGraphQlTest.CountingController.class)
@Import(QueryDepthGraphQlTest.CountingController.class)
class QueryDepthGraphQlTest extends AbstractGraphQlTest {

    private static final int TYPE_LEVELS_OF_DEVELOPMENT_TOOLS = 9;
    private static final String SEVENTEEN_LEVELS = followersOfFollowers("id");
    private static final String EIGHTEEN_LEVELS = followersOfFollowers("follower { id }");

    @Autowired
    private CountingController controller;

    @Test
    void oneLevelDeeperThanTheLimit_isRefused_andNothingIsResolved() {
        graphQlTester
                .document(EIGHTEEN_LEVELS)
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).singleElement().satisfies(error -> {
                    assertThat((Object) error.getErrorType()).isEqualTo(ErrorType.ValidationError);
                    assertThat(error.getMessage()).contains("Query depth 18 exceeds maximum allowed depth 17");
                }));

        assertThat(controller.calls).hasValue(0);
    }

    @Test
    void theLargestDepth_isAnswered() {
        graphQlTester.document(SEVENTEEN_LEVELS).execute().errors().verify();
    }

    @Test
    void theIntrospectionOfDevelopmentTools_isAnswered() {
        String introspection = IntrospectionQueryBuilder.build(IntrospectionQueryBuilder.Options.defaultOptions()
                .typeRefFragmentDepth(TYPE_LEVELS_OF_DEVELOPMENT_TOOLS));

        graphQlTester.document(introspection).execute().errors().verify();
    }

    private static String followersOfFollowers(String selection) {
        return "{ user(input: { id: 1 }) { " + "followers { edges { node { follower { ".repeat(3)
                + "followers { edges { node { " + selection + " } } }"
                + " } } } }".repeat(3) + " } }";
    }

    @RestController
    static class CountingController {

        private final AtomicInteger calls = new AtomicInteger();

        @QueryMapping
        public Object user() {
            calls.incrementAndGet();
            return null;
        }
    }
}
