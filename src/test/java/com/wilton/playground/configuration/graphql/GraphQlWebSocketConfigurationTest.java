package com.wilton.playground.configuration.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import io.micrometer.context.ContextSnapshotFactory;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.graphql.autoconfigure.GraphQlProperties;
import org.springframework.boot.http.converter.autoconfigure.ServerHttpMessageConvertersCustomizer;
import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.WebSocketGraphQlInterceptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.server.HandshakeHandler;

class GraphQlWebSocketConfigurationTest {

    private static final String WEB_ORIGIN = "https://playground.test";

    @Mock
    private WebGraphQlHandler webGraphQlHandler;

    @Mock
    private WebSocketSessionRegistry registry;

    @Mock
    private HandshakeHandler handshakeHandler;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(webGraphQlHandler.getWebSocketInterceptor()).thenReturn(mock(WebSocketGraphQlInterceptor.class));
        when(webGraphQlHandler.contextSnapshotFactory())
                .thenReturn(ContextSnapshotFactory.builder().build());
    }

    @Test
    void liveConnection_fromAnOriginTheAppAllows_isOpened() throws Exception {
        connectFrom(WEB_ORIGIN);

        verify(handshakeHandler).doHandshake(any(), any(), any(), any());
    }

    @Test
    void liveConnection_fromAnotherOrigin_isRefused() throws Exception {
        MockHttpServletResponse response = connectFrom("https://elsewhere.test");

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).isEmpty();
        verify(handshakeHandler, never()).doHandshake(any(), any(), any(), any());
    }

    private MockHttpServletResponse connectFrom(String origin) throws Exception {
        PlaygroundConfigurationProperties properties = new PlaygroundConfigurationProperties();
        properties.getCors().setAllowedOrigins(List.of(WEB_ORIGIN));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/graphql");
        request.addHeader("Origin", origin);
        MockHttpServletResponse response = new MockHttpServletResponse();

        new GraphQlWebSocketConfiguration()
                .graphQlWebSocketHandler(
                        webGraphQlHandler,
                        new GraphQlProperties(),
                        new StaticListableBeanFactory().getBeanProvider(ServerHttpMessageConvertersCustomizer.class),
                        registry,
                        properties)
                .initWebSocketHttpRequestHandler(handshakeHandler)
                .handleRequest(request, response);
        return response;
    }
}
