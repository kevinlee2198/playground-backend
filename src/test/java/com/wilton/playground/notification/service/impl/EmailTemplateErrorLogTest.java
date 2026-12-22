package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.configuration.properties.PlaygroundEmailProperties;
import com.wilton.playground.notification.service.dto.EmailTemplate;
import com.wilton.playground.notification.service.dto.SendEmailRequest;
import com.wilton.playground.notification.service.impl.dto.SendEmailApplicationEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.thymeleaf.spring6.SpringTemplateEngine;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ExtendWith(OutputCaptureExtension.class)
class EmailTemplateErrorLogTest {

    private static final String RECIPIENT = "recipient@example.com";
    private static final String TEMPLATE_NAME = "faulty-template";

    @Configuration
    @EnableConfigurationProperties(PlaygroundEmailProperties.class)
    @Import({EmailServiceImpl.class, EmailEventListener.class, SpringTemplateEngine.class})
    static class EmailConfiguration {}

    @MockitoBean
    @SuppressWarnings("unused")
    private JavaMailSender mailSender;

    @Autowired
    private EmailEventListener listener;

    @Test
    void faultyTemplate_logsOurFailureLine_butNoVariableValue(CapturedOutput output) {
        EmailTemplate template = mock(EmailTemplate.class);
        when(template.getTemplateName()).thenReturn(TEMPLATE_NAME);
        when(template.getSubjectExpression()).thenReturn("[(${address ? 'a' : 'b'})]");

        listener.onSendEmail(new SendEmailApplicationEvent(List.of(SendEmailRequest.builder()
                .recipientEmail(RECIPIENT)
                .template(template)
                .templateVariables(Map.of("address", RECIPIENT))
                .build())));

        assertThat(output.getAll().contains("Failed to send email with template " + TEMPLATE_NAME))
                .as("our own failure line is in the log")
                .isTrue();
        assertThat(output.getAll().contains(RECIPIENT))
                .as("the address is in the log")
                .isFalse();
    }
}
