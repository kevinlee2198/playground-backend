package com.wilton.playground.notification.service.dto;

/**
 * What the viewer may do to one chat room, computed by {@code ChatRoomService.capabilitiesFor}. Each flag
 * mirrors every service-side check of its mutation, so a true flag means the mutation is not refused for
 * the room itself. Target-dependent refusals (who is being added, removed or re-roled) cannot be known
 * from the room alone and are not reflected.
 */
public record ChatRoomCapabilities(
        boolean sendMessage,
        boolean addMember,
        boolean removeMember,
        boolean rename,
        boolean leave,
        boolean updateMemberRole) {

    public static final ChatRoomCapabilities NONE = new ChatRoomCapabilities(false, false, false, false, false, false);
}
