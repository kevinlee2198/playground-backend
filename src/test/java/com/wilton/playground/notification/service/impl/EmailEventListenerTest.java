package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.notification.service.EmailService;
import com.wilton.playground.notification.service.dto.EmailTemplate;
import com.wilton.playground.notification.service.dto.SendEmailRequest;
import com.wilton.playground.notification.service.impl.dto.SendEmailApplicationEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;

@ExtendWith(OutputCaptureExtension.class)
class EmailEventListenerTest {

    private static final String RECIPIENT = "recipient@example.com";
    private static final String TEMPLATE_NAME = "test-template";

    private EmailService emailService;
    private EmailTemplate template;
    private EmailEventListener listener;

    @BeforeEach
    void setUp() {
        emailService = mock(EmailService.class);
        template = mock(EmailTemplate.class);
        when(template.getTemplateName()).thenReturn(TEMPLATE_NAME);
        listener = new EmailEventListener(emailService);
    }

    @Test
    void failedSend_logsTheTemplateAndTheFailure_butNoAddress(CapturedOutput output) {
        SendEmailRequest request = request(RECIPIENT);
        doThrow(failureNaming(RECIPIENT)).when(emailService).send(request);

        listener.onSendEmail(new SendEmailApplicationEvent(List.of(request)));

        for (String expected :
                List.of(TEMPLATE_NAME, MailSendException.class.getName(), IllegalStateException.class.getName())) {
            assertThat(output.getAll().contains(expected))
                    .as("%s is in the log", expected)
                    .isTrue();
        }
        assertThat(output.getAll().contains(RECIPIENT))
                .as("the address is in the log")
                .isFalse();
    }

    @Test
    void failedSend_doesNotStopTheNextRequest() {
        SendEmailRequest failing = request(RECIPIENT);
        SendEmailRequest next = request("next@example.com");
        doThrow(failureNaming(RECIPIENT)).when(emailService).send(failing);

        listener.onSendEmail(new SendEmailApplicationEvent(List.of(failing, next)));

        verify(emailService).send(next);
    }

    @Test
    void event_printsNoAddress() {
        SendEmailApplicationEvent event = new SendEmailApplicationEvent(List.of(request(RECIPIENT)));

        assertThat(event.toString().contains(RECIPIENT))
                .as("the event prints the address")
                .isFalse();
    }

    private static MailSendException failureNaming(String address) {
        return new MailSendException(
                "Invalid address " + address, new IllegalStateException("550 rejected <" + address + ">"));
    }

    private SendEmailRequest request(String recipient) {
        return SendEmailRequest.builder()
                .recipientEmail(recipient)
                .template(template)
                .templateVariables(Map.of())
                .build();
    }
}
