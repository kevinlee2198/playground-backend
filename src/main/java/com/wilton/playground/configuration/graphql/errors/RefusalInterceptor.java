package com.wilton.playground.configuration.graphql.errors;

import com.wilton.playground.common.controller.dto.error.InputError;
import com.wilton.playground.common.controller.dto.error.RateLimitedError;
import com.wilton.playground.common.controller.dto.error.RefusedError;
import com.wilton.playground.common.exception.InputException;
import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.common.exception.RefusedException;
import com.wilton.playground.common.reference.RequestReference;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;

class RefusalInterceptor implements MethodInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RefusalInterceptor.class);

    private static final String OUR_PACKAGE = "com.wilton.playground.";

    private static final int RETRY_AFTER_SECONDS = 60;

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Method mutation = invocation.getMethod();
        if (mutation.getReturnType() != Object.class || UnconvertedMutations.NAMES.contains(mutation.getName())) {
            return invocation.proceed();
        }
        try {
            return invocation.proceed();
        } catch (RefusedException | AccessDeniedException refusal) {
            return new RefusedError(logged(mutation, refusal));
        } catch (InputException refusal) {
            return new InputError(logged(mutation, refusal));
        } catch (RateLimitedException refusal) {
            return new RateLimitedError("Too many in a short time", RETRY_AFTER_SECONDS, logged(mutation, refusal));
        }
    }

    private static String logged(Method mutation, RuntimeException refusal) {
        String reference = RequestReference.current();
        StackTraceElement origin = originOf(refusal);
        String className = origin.getClassName();
        log.info(
                "Refused Mutation.{}: {} at {}.{}, reference {}",
                mutation.getName(),
                refusal.getClass().getSimpleName(),
                className.substring(className.lastIndexOf('.') + 1),
                origin.getMethodName(),
                reference);
        return reference;
    }

    private static StackTraceElement originOf(RuntimeException refusal) {
        StackTraceElement[] frames = refusal.getStackTrace();
        return Arrays.stream(frames)
                .filter(frame -> frame.getClassName().startsWith(OUR_PACKAGE))
                .findFirst()
                .orElse(frames[0]);
    }
}
