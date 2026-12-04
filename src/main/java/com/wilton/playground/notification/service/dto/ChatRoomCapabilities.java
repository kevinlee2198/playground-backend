package com.wilton.playground.notification.service.dto;

public record ChatRoomCapabilities(
        boolean sendMessage,
        boolean addMember,
        boolean removeMember,
        boolean rename,
        boolean leave,
        boolean updateMemberRole) {

    public static final ChatRoomCapabilities NONE = new ChatRoomCapabilities(false, false, false, false, false, false);
}
