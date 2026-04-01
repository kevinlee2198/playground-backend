package com.wilton.playground.configuration.graphql;

import io.micrometer.context.ContextRegistry;
import io.micrometer.context.integration.Slf4jThreadLocalAccessor;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MdcContextPropagationConfiguration {
    public MdcContextPropagationConfiguration() {
        ContextRegistry.getInstance().registerThreadLocalAccessor(new Slf4jThreadLocalAccessor());
    }
}
