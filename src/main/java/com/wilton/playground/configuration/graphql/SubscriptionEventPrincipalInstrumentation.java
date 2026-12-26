package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import graphql.ExecutionResult;
import graphql.GraphQLContext;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.parameters.InstrumentationFieldParameters;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class SubscriptionEventPrincipalInstrumentation implements Instrumentation {

    private final BlockedUserContext.Factory blockedUserContextFactory;

    @Autowired
    public SubscriptionEventPrincipalInstrumentation(BlockedUserContext.Factory blockedUserContextFactory) {
        this.blockedUserContextFactory = blockedUserContextFactory;
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginSubscribedFieldEvent(
            InstrumentationFieldParameters parameters, InstrumentationState state) {
        ExecutionContext execution = parameters.getExecutionContext();
        GraphQLContext context = execution.getGraphQLContext();
        if (context.get(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY) instanceof PlaygroundPrincipal pp) {
            pp.attributes().clear();
            if (context.hasKey(AuthenticationGraphQlInterceptor.BLOCKED_CONTEXT_KEY)) {
                context.put(
                        AuthenticationGraphQlInterceptor.BLOCKED_CONTEXT_KEY,
                        AuthenticationGraphQlInterceptor.blockedUserContextFor(pp, blockedUserContextFactory));
            }
        }
        execution.getDataLoaderRegistry().getDataLoaders().forEach(DataLoader::clearAll);
        return Instrumentation.super.beginSubscribedFieldEvent(parameters, state);
    }
}
