package com.wilton.playground.notification.service.dto;

import java.util.Map;
import java.util.Objects;

public class SendEmailRequest {
    private String recipientEmail;
    private EmailTemplate template;
    private Map<String, Object> templateVariables;

    private SendEmailRequest(Builder builder) {
        this.recipientEmail = builder.recipientEmail;
        this.template = builder.template;
        this.templateVariables = builder.templateVariables;
    }

    public String getRecipientEmail() {
        return recipientEmail;
    }

    public EmailTemplate getTemplate() {
        return template;
    }

    public Map<String, Object> getTemplateVariables() {
        return templateVariables;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String recipientEmail;
        private EmailTemplate template;
        private Map<String, Object> templateVariables;

        public Builder recipientEmail(String recipientEmail) {
            this.recipientEmail = recipientEmail;
            return this;
        }

        public Builder template(EmailTemplate template) {
            this.template = template;
            return this;
        }

        public Builder templateVariables(Map<String, Object> templateVariables) {
            this.templateVariables = templateVariables;
            return this;
        }

        public SendEmailRequest build() {
            Objects.requireNonNull(recipientEmail, "recipientEmail must not be null");
            Objects.requireNonNull(template, "template must not be null");
            return new SendEmailRequest(this);
        }
    }
}
