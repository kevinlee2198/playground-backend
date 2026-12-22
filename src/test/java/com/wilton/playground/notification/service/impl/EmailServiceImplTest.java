package com.wilton.playground.notification.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.configuration.properties.PlaygroundEmailProperties;
import com.wilton.playground.notification.service.dto.EmailTemplate;
import com.wilton.playground.notification.service.dto.SendEmailRequest;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

@ExtendWith(OutputCaptureExtension.class)
class EmailServiceImplTest {

    private static final String RECIPIENT = "recipient@example.com";
    private static final String TEMPLATE_NAME = "test-template";

    @Test
    void send_fillsTheSubject_andLogsTheTemplateButNoAddress(CapturedOutput output) throws MessagingException {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SpringTemplateEngine templateEngine = mock(SpringTemplateEngine.class);
        PlaygroundEmailProperties properties = mock(PlaygroundEmailProperties.class);
        EmailTemplate template = mock(EmailTemplate.class);
        MimeMessage message = new MimeMessage((Session) null);
        when(mailSender.createMimeMessage()).thenReturn(message);
        when(templateEngine.process(eq("email/" + TEMPLATE_NAME), any(Context.class)))
                .thenReturn("<p>Hello</p>");
        when(properties.getFromAddress()).thenReturn("sender@example.com");
        when(template.getTemplateName()).thenReturn(TEMPLATE_NAME);
        when(template.getSubjectExpression()).thenReturn("Join [(${place})]");

        new EmailServiceImpl(mailSender, templateEngine, properties)
                .send(SendEmailRequest.builder()
                        .recipientEmail(RECIPIENT)
                        .template(template)
                        .templateVariables(Map.of("place", "Kevin's Bar & Grill"))
                        .build());

        verify(mailSender).send(message);
        assertThat(message.getSubject()).isEqualTo("Join Kevin's Bar & Grill");
        assertThat(output.getAll().contains(TEMPLATE_NAME))
                .as("the template name is in the log")
                .isTrue();
        assertThat(output.getAll().contains(RECIPIENT))
                .as("the address is in the log")
                .isFalse();
    }
}
