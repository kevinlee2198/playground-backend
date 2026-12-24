package com.wilton.playground.common.reference;

import graphql.GraphQLContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.slf4j.MDC;

/** The random id that names one request, or one operation on a socket, in the answer and in the log. */
public final class RequestReference {

    /** The key of the reference in a servlet request and in a GraphQL context. */
    public static final String ATTRIBUTE = RequestReference.class.getName();

    public static final String LOG_KEY = "requestId";

    private RequestReference() {}

    public static String newReference() {
        return UUID.randomUUID().toString();
    }

    public static String of(HttpServletRequest request) {
        return (String) request.getAttribute(ATTRIBUTE);
    }

    public static String of(GraphQLContext context) {
        return context.get(ATTRIBUTE);
    }

    public static String current() {
        return MDC.get(LOG_KEY);
    }
}
