package com.wilton.playground.notification.service.dto;

public enum EmailTemplate {
// Templates added here as email triggers are wired up.
// Each value maps to a Thymeleaf template file in templates/email/.
;

    private final String subjectExpression;
    private final String templateName;

    EmailTemplate(String subjectExpression, String templateName) {
        this.subjectExpression = subjectExpression;
        this.templateName = templateName;
    }

    public String getSubjectExpression() {
        return subjectExpression;
    }

    public String getTemplateName() {
        return templateName;
    }
}
