package com.wilton.playground.notification.service.dto;

public enum EmailTemplate {
    ;

    private final String subjectExpression;
    private final String templateName;

    EmailTemplate(String subjectExpression, String templateName) {
        this.subjectExpression = subjectExpression;
        this.templateName = templateName;
    }

    /**
     * A Thymeleaf TEXT template for the subject line. Write variables unescaped, as {@code [(${name})]}: the
     * {@code [[${name}]]} form escapes for HTML, so an apostrophe would reach the subject as {@code &#39;}.
     */
    public String getSubjectExpression() {
        return subjectExpression;
    }

    public String getTemplateName() {
        return templateName;
    }
}
