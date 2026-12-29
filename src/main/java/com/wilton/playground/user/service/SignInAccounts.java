package com.wilton.playground.user.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.wilton.playground.common.http.OutgoingRequests;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Component
class SignInAccounts {

    private static final Logger log = LoggerFactory.getLogger(SignInAccounts.class);

    private static final String CLIENT_ID = "playground-server";
    private static final Duration TIME_LIMIT = Duration.ofSeconds(10);

    private final RestClient client;
    private final String tokenAddress;
    private final String accountAddress;
    private final String clientSecret;

    @Autowired
    SignInAccounts(
            RestClient.Builder builder,
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}") String issuer,
            @Value("${playground.sign-in-server.client-secret:}") String clientSecret) {
        this(client(builder.requestFactory(OutgoingRequests.answeringWithin(TIME_LIMIT))), issuer, clientSecret);
    }

    SignInAccounts(RestClient client, String issuer, String clientSecret) {
        this.client = client;
        this.tokenAddress = issuer + "/protocol/openid-connect/token";
        this.accountAddress = issuer.replace("/realms/", "/admin/realms/") + "/users/{subject}";
        this.clientSecret = clientSecret;
        if (!canBeRemoved()) {
            log.warn(
                    "playground.sign-in-server.client-secret is not set: a deleted account stays at the sign-in server");
        }
    }

    static RestClient client(RestClient.Builder builder) {
        return OutgoingRequests.withoutTheAddressInTraces(builder).build();
    }

    boolean canBeRemoved() {
        return StringUtils.hasText(clientSecret);
    }

    void remove(String subject) {
        String token = token();
        client.delete()
                .uri(accountAddress, subject)
                .headers(headers -> headers.setBearerAuth(token))
                .retrieve()
                .onStatus(HttpStatus.NOT_FOUND::equals, (_, _) -> {})
                .onStatus(status -> status != HttpStatus.NO_CONTENT, (_, answer) -> {
                    throw new RestClientResponseException(
                            "The account was not removed",
                            answer.getStatusCode(),
                            answer.getStatusText(),
                            null,
                            null,
                            null);
                })
                .toBodilessEntity();
    }

    private String token() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        return client.post()
                .uri(tokenAddress)
                // Spring logs a form with its values at DEBUG, but no headers. Keycloak decodes the secret.
                .headers(headers ->
                        headers.setBasicAuth(CLIENT_ID, URLEncoder.encode(clientSecret, StandardCharsets.UTF_8)))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(TokenAnswer.class)
                .accessToken();
    }

    private record TokenAnswer(@JsonProperty("access_token") String accessToken) {}
}
