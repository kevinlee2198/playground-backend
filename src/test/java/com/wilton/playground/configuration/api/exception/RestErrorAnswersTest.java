package com.wilton.playground.configuration.api.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.BearerTokenErrors;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@ExtendWith(OutputCaptureExtension.class)
class RestErrorAnswersTest {

    private static final String MARKER = "leaked-marker";

    private static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(new IllegalStateException(MARKER, new IllegalArgumentException(MARKER)), 500),
                Arguments.of(new BadCredentialsException(MARKER), 401),
                Arguments.of(new InvalidBearerTokenException(MARKER, new IllegalArgumentException(MARKER)), 401),
                Arguments.of(new OAuth2AuthenticationException(new OAuth2Error("invalid_client", MARKER, null)), 401),
                Arguments.of(new OAuth2AuthenticationException(BearerTokenErrors.invalidRequest(MARKER)), 400),
                Arguments.of(new InsufficientAuthenticationException(MARKER), 403),
                Arguments.of(new AccessDeniedException(MARKER), 403));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void theMessageOfAFailure_isNeitherAnsweredNorLogged_andItsClassIsLogged(
            Exception failure, int status, CapturedOutput output) throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new FailingController(failure))
                .setControllerAdvice(new SpringSecurityExceptionHandlerAdvice(), new DefaultExceptionHandlerAdvice())
                .build();

        MockHttpServletResponse answer =
                mvc.perform(MockMvcRequestBuilders.get("/failing")).andReturn().getResponse();

        assertThat(answer.getStatus()).isEqualTo(status);
        assertThat(answer.getContentAsString()).contains("\"status\":" + status).doesNotContain(MARKER);
        assertThat(output.getAll()).contains(failure.getClass().getSimpleName()).doesNotContain(MARKER);
    }

    @RestController
    private record FailingController(Exception failure) {

        @GetMapping("/failing")
        public void fail() throws Exception {
            throw failure;
        }
    }
}
