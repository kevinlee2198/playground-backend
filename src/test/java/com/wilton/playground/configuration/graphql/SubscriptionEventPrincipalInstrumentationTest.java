package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import graphql.GraphQLContext;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.parameters.InstrumentationFieldParameters;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class SubscriptionEventPrincipalInstrumentationTest {

    @Mock
    private InstrumentationFieldParameters parameters;

    @Mock
    private ExecutionContext executionContext;

    private SubscriptionEventPrincipalInstrumentation instrumentation;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(parameters.getExecutionContext()).thenReturn(executionContext);
        instrumentation = new SubscriptionEventPrincipalInstrumentation();
    }

    @Nested
    class BeginSubscribedFieldEvent {

        @Test
        void principalInContext_memoisedAttributesCleared() {
            PlaygroundPrincipal principal = TestConstants.principal(1L);
            principal.attributes().put("league.roles", "memoised");
            when(executionContext.getGraphQLContext())
                    .thenReturn(GraphQLContext.newContext()
                            .of(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY, principal)
                            .build());

            instrumentation.beginSubscribedFieldEvent(parameters, null);

            assertThat(principal.attributes()).isEmpty();
        }

        @Test
        void noPrincipalInContext_isNoOp() {
            when(executionContext.getGraphQLContext())
                    .thenReturn(GraphQLContext.newContext().build());

            assertThatNoException().isThrownBy(() -> instrumentation.beginSubscribedFieldEvent(parameters, null));
        }

        @Test
        void otherTypeUnderPrincipalKey_isNoOp() {
            when(executionContext.getGraphQLContext())
                    .thenReturn(GraphQLContext.newContext()
                            .of(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY, "not-a-principal")
                            .build());

            assertThatNoException().isThrownBy(() -> instrumentation.beginSubscribedFieldEvent(parameters, null));
        }
    }
}
