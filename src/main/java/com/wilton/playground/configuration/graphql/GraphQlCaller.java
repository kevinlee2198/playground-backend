package com.wilton.playground.configuration.graphql;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import graphql.GraphQLContext;

public final class GraphQlCaller {

    private GraphQlCaller() {}

    public static boolean isAnonymous(GraphQLContext context) {
        return !(context.get(AuthenticationGraphQlInterceptor.PRINCIPAL_KEY) instanceof PlaygroundPrincipal principal)
                || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id());
    }
}
