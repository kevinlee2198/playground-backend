package com.wilton.playground.configuration.security;

import com.netflix.graphql.dgs.context.DgsContext;
import com.netflix.graphql.dgs.internal.DgsWebMvcRequestData;
import com.netflix.graphql.dgs.internal.method.ArgumentResolver;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.DataFetchingEnvironmentImpl;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.MethodParameter;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.NativeWebRequest;

/**
 * Enables the @AuthenticationPrincipal argument in a DGS query
 */
@Component
public class DgsAuthenticationPrincipalArgumentResolver implements ArgumentResolver {

    private static final AuthenticationPrincipalArgumentResolver principalArgumentResolver = new AuthenticationPrincipalArgumentResolver();

    @Nullable
    @Override
    public Object resolveArgument(@NotNull MethodParameter methodParameter, @NotNull DataFetchingEnvironment dataFetchingEnvironment) {
        DgsContext context = ((DataFetchingEnvironmentImpl) dataFetchingEnvironment).getContext();
        DgsWebMvcRequestData requestData = (DgsWebMvcRequestData) context.getRequestData();
        NativeWebRequest request = requestData == null ? null : (NativeWebRequest) requestData.getWebRequest();
        return principalArgumentResolver.resolveArgument(methodParameter, null, request, null);
    }

    @Override
    public boolean supportsParameter(@NotNull MethodParameter methodParameter) {
        return principalArgumentResolver.supportsParameter(methodParameter);
    }
}
