package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

final class GraphQlSocket implements AutoCloseable, WebSocket.Listener {

    private final BlockingQueue<String> received = new LinkedBlockingQueue<>();
    private final StringBuilder partial = new StringBuilder();
    private final ObjectMapper json;
    private final WebSocket socket;
    private int nextId;

    private GraphQlSocket(HttpClient client, URI address, ObjectMapper json, Map<String, String> headers) {
        this.json = json;
        WebSocket.Builder builder = client.newWebSocketBuilder().subprotocols("graphql-transport-ws");
        headers.forEach(builder::header);
        this.socket = builder.buildAsync(address, this).join();
    }

    static GraphQlSocket connect(HttpClient client, URI address, ObjectMapper json, Map<String, Object> payload) {
        return connect(client, address, json, payload, Map.of());
    }

    static GraphQlSocket connect(
            HttpClient client,
            URI address,
            ObjectMapper json,
            Map<String, Object> payload,
            Map<String, String> headers) {
        GraphQlSocket socket = new GraphQlSocket(client, address, json, headers);
        try {
            socket.send(Map.of("type", "connection_init", "payload", payload));
            assertThat(socket.next().path("type").asString()).isEqualTo("connection_ack");
        } catch (Throwable e) {
            socket.close();
            throw e;
        }
        return socket;
    }

    JsonNode ask(String document) {
        nextId++;
        send(Map.of("id", String.valueOf(nextId), "type", "subscribe", "payload", Map.of("query", document)));
        return next();
    }

    JsonNode next() {
        try {
            String message = received.poll(10, TimeUnit.SECONDS);
            assertThat(message).as("a message within ten seconds").isNotNull();
            return json.readTree(message);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void send(Map<String, Object> message) {
        socket.sendText(json.writeValueAsString(message), true).join();
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        partial.append(data);
        if (last) {
            received.add(partial.toString());
            partial.setLength(0);
        }
        webSocket.request(1);
        return CompletableFuture.completedStage(null);
    }

    @Override
    public void close() {
        socket.abort();
    }
}
