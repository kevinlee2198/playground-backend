package com.wilton.playground.notification.controller.dto;

public class MemberLeftChatMessageGraphQLDto extends SystemChatMessageGraphQLDto {
    private Long memberId;

    public Long getMemberId() {
        return memberId;
    }

    public void setMemberId(Long memberId) {
        this.memberId = memberId;
    }
}
