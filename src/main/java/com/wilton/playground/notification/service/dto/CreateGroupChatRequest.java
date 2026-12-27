package com.wilton.playground.notification.service.dto;

import java.util.Set;
import java.util.UUID;

public class CreateGroupChatRequest {
    private UUID requestId;
    private String name;
    private Set<Long> members;

    public UUID getRequestId() {
        return requestId;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Set<Long> getMembers() {
        return members;
    }

    public void setMembers(Set<Long> members) {
        this.members = members;
    }
}
