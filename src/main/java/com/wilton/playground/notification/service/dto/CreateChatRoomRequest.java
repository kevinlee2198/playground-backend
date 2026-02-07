package com.wilton.playground.notification.service.dto;

import java.util.Set;

public class CreateChatRoomRequest {
    private String name;
    private Set<String> members;
    private boolean directMessage;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Set<String> getMembers() {
        return members;
    }

    public void setMembers(Set<String> members) {
        this.members = members;
    }

    public boolean isDirectMessage() {
        return directMessage;
    }

    public void setDirectMessage(boolean directMessage) {
        this.directMessage = directMessage;
    }
}
