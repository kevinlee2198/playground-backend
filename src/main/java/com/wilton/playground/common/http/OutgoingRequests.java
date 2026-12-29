package com.wilton.playground.common.http;

import io.micrometer.common.KeyValues;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.client.observation.DefaultClientRequestObservationConvention;
import org.springframework.web.client.RestClient;

/** For requests to other servers whose address holds a key or says who a person is. */
public final class OutgoingRequests {

    private static final Duration CONNECT_TIME_LIMIT = Duration.ofSeconds(2);

    private OutgoingRequests() {}

    /** Spring gives a trace the whole address of a request. With this it gets only the template of the address. */
    public static RestClient.Builder withoutTheAddressInTraces(RestClient.Builder builder) {
        return builder.observationConvention(new WithoutTheAddress());
    }

    /** The limit holds for the whole answer, connecting included, also when the answer arrives in small pieces. */
    public static ClientHttpRequestFactory answeringWithin(Duration limit) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIME_LIMIT).build());
        requests.setReadTimeout(limit);
        return requests;
    }

    private static class WithoutTheAddress extends DefaultClientRequestObservationConvention {

        @Override
        public KeyValues getHighCardinalityKeyValues(ClientRequestObservationContext context) {
            return KeyValues.empty();
        }
    }
}
