package com.wilton.playground.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.validation.constraints.AssertTrue;
import org.springframework.util.StringUtils;

@Entity
@DiscriminatorValue("TEXT")
public class TextChatMessage extends UserChatMessage {
    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    @AssertTrue(message = "must not be empty")
    private boolean isContentPresentUnlessDeleted() {
        return getDeletedDate() != null || StringUtils.hasLength(content);
    }
}
