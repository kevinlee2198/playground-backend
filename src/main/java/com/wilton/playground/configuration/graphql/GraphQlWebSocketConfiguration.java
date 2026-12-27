package com.wilton.playground.configuration.graphql;

import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.graphql.autoconfigure.GraphQlProperties;
import org.springframework.boot.http.converter.autoconfigure.ServerHttpMessageConvertersCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;

@Configuration
class GraphQlWebSocketConfiguration {

    @Bean
    public GraphQlWebSocketHandler graphQlWebSocketHandler(
            WebGraphQlHandler webGraphQlHandler,
            GraphQlProperties properties,
            ObjectProvider<ServerHttpMessageConvertersCustomizer> customizers,
            WebSocketSessionRegistry registry,
            PlaygroundConfigurationProperties configurationProperties) {
        Duration initTimeout = properties.getWebsocket().getConnectionInitTimeout();
        Duration keepAlive = properties.getWebsocket().getKeepAlive();
        return new SessionTrackingGraphQlWebSocketHandler(
                webGraphQlHandler,
                getJsonConverter(customizers),
                initTimeout,
                keepAlive,
                configurationProperties.getCors(),
                registry);
    }

    @Bean("webSocketExpiryTaskScheduler")
    public TaskScheduler webSocketExpiryTaskScheduler() {
        SimpleAsyncTaskScheduler scheduler = new SimpleAsyncTaskScheduler();
        scheduler.setVirtualThreads(true);
        scheduler.setThreadNamePrefix("ws-expiry-");
        return scheduler;
    }

    @SuppressWarnings("unchecked")
    private HttpMessageConverter<Object> getJsonConverter(
            ObjectProvider<ServerHttpMessageConvertersCustomizer> customizers) {
        HttpMessageConverters.ServerBuilder builder =
                HttpMessageConverters.forServer().registerDefaults();
        customizers.forEach(c -> c.customize(builder));
        for (HttpMessageConverter<?> converter : builder.build()) {
            if (converter.canRead(Map.class, MediaType.APPLICATION_JSON)) {
                return (HttpMessageConverter<Object>) converter;
            }
        }
        throw new IllegalStateException("No JSON HttpMessageConverter found");
    }
}
