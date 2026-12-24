package com.wilton.playground.configuration.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.reference.RequestReference;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestReferenceFilterTest {

    private final RequestReferenceFilter filter = new RequestReferenceFilter();
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @Test
    void theReference_isInTheRequestAndTheLoggingContext_onlyWhileTheRequestRuns() throws Exception {
        AtomicReference<String> logged = new AtomicReference<>();

        run((_, _) -> logged.set(MDC.get(RequestReference.LOG_KEY)));

        assertThat(RequestReference.of(request)).hasSize(36).isEqualTo(logged.get());
        assertThat(MDC.get(RequestReference.LOG_KEY)).isNull();
    }

    @Test
    void aFailingRequest_leavesNothingInTheLoggingContext() {
        assertThatThrownBy(() -> run((_, _) -> {
                    throw new ServletException();
                }))
                .isInstanceOf(ServletException.class);

        assertThat(MDC.get(RequestReference.LOG_KEY)).isNull();
    }

    @Test
    void theAsyncDispatch_keepsTheReferenceOfTheRequest() throws Exception {
        run((_, _) -> {});
        String reference = RequestReference.of(request);

        request.setDispatcherType(DispatcherType.ASYNC);
        run((_, _) -> {});

        assertThat(RequestReference.of(request)).isEqualTo(reference);
    }

    private void run(FilterChain chain) throws Exception {
        filter.doFilter(request, new MockHttpServletResponse(), chain);
    }
}
