package com.wilton.playground.configuration.graphql.errors;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.AbstractIntegrationTest;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.PointcutAdvisor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.stereotype.Controller;

@Tag("conventions")
class RefusalAdvisorTest extends AbstractIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void everyMutation_isAdvised() {
        List<Handler> mutations = handlers(Handler::isAMutation);

        assertThat(mutations).isNotEmpty();
        assertThat(mutations.stream().filter(mutation -> !mutation.isAdvised()))
                .as("mutations whose refusals would stay top-level errors")
                .isEmpty();
    }

    @Test
    void nothingElse_isAdvised_exceptResolveUrl() {
        List<Handler> others = handlers(handler -> !handler.isAMutation());

        assertThat(others.stream().filter(Handler::isAdvised))
                .as("methods that would answer a type their field does not have")
                .extracting(Handler::toString)
                .containsExactly("GameMediaController.resolveUrl");
    }

    private List<Handler> handlers(Predicate<Handler> kind) {
        return context.getBeansWithAnnotation(Controller.class).values().stream()
                .flatMap(controller -> Arrays.stream(
                                AopUtils.getTargetClass(controller).getDeclaredMethods())
                        .map(method -> new Handler(controller, method)))
                .filter(kind)
                .toList();
    }

    private record Handler(Object controller, Method method) {

        boolean isAMutation() {
            return method.isAnnotationPresent(MutationMapping.class);
        }

        boolean isAdvised() {
            return controller instanceof Advised advised
                    && Arrays.stream(advised.getAdvisors())
                            .filter(advisor -> advisor.getAdvice() instanceof RefusalInterceptor)
                            .map(PointcutAdvisor.class::cast)
                            .anyMatch(advisor -> advisor.getPointcut()
                                    .getMethodMatcher()
                                    .matches(method, method.getDeclaringClass()));
        }

        @Override
        public String toString() {
            return method.getDeclaringClass().getSimpleName() + "." + method.getName();
        }
    }
}
