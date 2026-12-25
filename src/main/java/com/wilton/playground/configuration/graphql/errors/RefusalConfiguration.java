package com.wilton.playground.configuration.graphql.errors;

import java.lang.reflect.Method;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;

@Configuration(proxyBeanMethods = false)
class RefusalConfiguration {

    private static final int OUTSIDE_THE_TRANSACTION = Ordered.LOWEST_PRECEDENCE - 1;

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    public static Advisor refusalAdvisor() {
        DefaultPointcutAdvisor advisor =
                new DefaultPointcutAdvisor(new MutationsAndResolveUrl(), new RefusalInterceptor());
        advisor.setOrder(OUTSIDE_THE_TRANSACTION);
        return advisor;
    }

    private static final class MutationsAndResolveUrl extends StaticMethodMatcherPointcut {

        @Override
        public boolean matches(Method method, Class<?> targetClass) {
            return method.isAnnotationPresent(MutationMapping.class)
                    || (method.isAnnotationPresent(QueryMapping.class)
                            && method.getName().equals("resolveUrl"));
        }
    }
}
