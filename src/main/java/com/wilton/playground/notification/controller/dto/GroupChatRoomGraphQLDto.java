package com.wilton.playground.notification.controller.dto;

public class GroupChatRoomGraphQLDto extends ChatRoomGraphQLDto {
    private String name;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
