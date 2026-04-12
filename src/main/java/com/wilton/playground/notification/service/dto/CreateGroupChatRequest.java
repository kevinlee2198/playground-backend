package com.wilton.playground.notification.service.dto;

import java.util.Set;

public class CreateGroupChatRequest {
    private String name;
    private Set<Long> members;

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
