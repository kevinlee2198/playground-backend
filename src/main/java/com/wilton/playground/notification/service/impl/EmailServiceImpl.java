package com.wilton.playground.notification.service.impl;

import com.wilton.playground.configuration.properties.PlaygroundEmailProperties;
import com.wilton.playground.notification.service.EmailService;
import com.wilton.playground.notification.service.dto.SendEmailRequest;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;

@Service
public class EmailServiceImpl implements EmailService {
    private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);

    private final JavaMailSender mailSender;
    private final SpringTemplateEngine templateEngine;
    private final PlaygroundEmailProperties playgroundEmailProperties;
    private final TemplateEngine subjectTemplateEngine;

    @Autowired
    public EmailServiceImpl(
            JavaMailSender mailSender,
            SpringTemplateEngine templateEngine,
            PlaygroundEmailProperties playgroundEmailProperties) {
        this.mailSender = mailSender;
        this.templateEngine = templateEngine;
        this.playgroundEmailProperties = playgroundEmailProperties;

        TemplateEngine subjectEngine = new TemplateEngine();
        StringTemplateResolver resolver = new StringTemplateResolver();
        resolver.setTemplateMode(TemplateMode.TEXT);
        subjectEngine.setTemplateResolver(resolver);
        this.subjectTemplateEngine = subjectEngine;
    }

    @Override
    public void send(SendEmailRequest request) {
        var template = request.getTemplate();

        Context context = new Context();
        context.setVariables(request.getTemplateVariables());

        String subject = subjectTemplateEngine.process(template.getSubjectExpression(), context);
        String htmlBody = templateEngine.process("email/" + template.getTemplateName(), context);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true);
            helper.setTo(request.getRecipientEmail());
            helper.setFrom(playgroundEmailProperties.getFromAddress());
            helper.setSubject(subject);
            helper.setText(htmlBody, true);
            mailSender.send(message);
        } catch (MessagingException e) {
            throw new RuntimeException("Failed to build or send email", e);
        }
        log.info("Sent email to {} with template {}", request.getRecipientEmail(), template.getTemplateName());
    }
}
