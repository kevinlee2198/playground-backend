package com.wilton.playground.notification.service.dto;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;

class SendEmailRequestTest {

    @Test
    void build_withoutTemplate_fails() {
        SendEmailRequest.Builder builder = SendEmailRequest.builder().recipientEmail("recipient@example.com");

        assertThatThrownBy(builder::build)
                .isInstanceOf(NullPointerException.class)
                .hasMessage("template must not be null");
    }

    @Test
    void build_withoutRecipient_fails() {
        SendEmailRequest.Builder builder = SendEmailRequest.builder().template(mock(EmailTemplate.class));

        assertThatThrownBy(builder::build)
                .isInstanceOf(NullPointerException.class)
                .hasMessage("recipientEmail must not be null");
    }
}
