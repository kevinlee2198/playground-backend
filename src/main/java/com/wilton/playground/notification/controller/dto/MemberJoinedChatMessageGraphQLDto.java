package com.wilton.playground.notification.controller.dto;

public class MemberJoinedChatMessageGraphQLDto extends SystemChatMessageGraphQLDto {
    private Long memberId;

    public Long getMemberId() {
        return memberId;
    }

    public void setMemberId(Long memberId) {
        this.memberId = memberId;
    }
}
