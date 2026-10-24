package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import graphql.ExecutionResult;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.parameters.InstrumentationFieldParameters;
import org.springframework.stereotype.Component;

/**
 * Clears the principal's memoised attributes before each subscription event, so roles are re-loaded
 * per push and a member removed mid-subscription loses access on the next one. Safe because {@link
 * AuthenticationGraphQlInterceptor} gives every operation its own principal copy.
 */
@Component
public class SubscriptionEventPrincipalInstrumentation implements Instrumentation {

    @Override
    public InstrumentationContext<ExecutionResult> beginSubscribedFieldEvent(
            InstrumentationFieldParameters parameters, InstrumentationState state) {
        Object principal = parameters
                .getExecutionContext()
                .getGraphQLContext()
                .get(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY);
        if (principal instanceof PlaygroundPrincipal pp) {
            pp.attributes().clear();
        }
        return Instrumentation.super.beginSubscribedFieldEvent(parameters, state);
    }
}
