package com.wilton.playground.notification.controller.dto;

public class CreateDirectMessageResponseGraphQLDto {
    private ChatRoomGraphQLDto chatRoom;

    public ChatRoomGraphQLDto getChatRoom() {
        return chatRoom;
    }

    public void setChatRoom(ChatRoomGraphQLDto chatRoom) {
        this.chatRoom = chatRoom;
    }
}
