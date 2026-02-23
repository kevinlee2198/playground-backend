package com.wilton.playground.notification.controller.dto;

public class MemberLeftChatMessageGraphQLDto extends SystemChatMessageGraphQLDto {
    private String memberId;

    public String getMemberId() {
        return memberId;
    }

    public void setMemberId(String memberId) {
        this.memberId = memberId;
    }
}
