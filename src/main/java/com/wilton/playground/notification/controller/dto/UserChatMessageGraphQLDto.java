package com.wilton.playground.notification.controller.dto;

import com.wilton.playground.common.api.HasUserGraphQLDto;
import java.time.Instant;

public abstract class UserChatMessageGraphQLDto extends ChatMessageGraphQLDto implements HasUserGraphQLDto {
    private String userId;
    private Instant updatedDate;
    private Instant deletedDate;
    private Long replyToId;

    @Override
    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public Instant getUpdatedDate() {
        return updatedDate;
    }

    public void setUpdatedDate(Instant updatedDate) {
        this.updatedDate = updatedDate;
    }

    public Instant getDeletedDate() {
        return deletedDate;
    }

    public void setDeletedDate(Instant deletedDate) {
        this.deletedDate = deletedDate;
    }

    public Long getReplyToId() {
        return replyToId;
    }

    public void setReplyToId(Long replyToId) {
        this.replyToId = replyToId;
    }
}
