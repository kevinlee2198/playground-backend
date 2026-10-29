package com.wilton.playground.notification.controller.dto;

/**
 * Identity equality on purpose: the batch loader keys results by {@link ChatRoomGraphQLDto} and a value-equal
 * cached instance would serve stale capabilities on later pushes.
 */
public class ChatRoomViewerCanGraphQLDto {
    private final boolean sendMessage;
    private final boolean addMember;
    private final boolean removeMember;
    private final boolean rename;
    private final boolean leave;
    private final boolean updateMemberRole;

    public ChatRoomViewerCanGraphQLDto(
            boolean sendMessage,
            boolean addMember,
            boolean removeMember,
            boolean rename,
            boolean leave,
            boolean updateMemberRole) {
        this.sendMessage = sendMessage;
        this.addMember = addMember;
        this.removeMember = removeMember;
        this.rename = rename;
        this.leave = leave;
        this.updateMemberRole = updateMemberRole;
    }

    public boolean isSendMessage() {
        return sendMessage;
    }

    public boolean isAddMember() {
        return addMember;
    }

    public boolean isRemoveMember() {
        return removeMember;
    }

    public boolean isRename() {
        return rename;
    }

    public boolean isLeave() {
        return leave;
    }

    public boolean isUpdateMemberRole() {
        return updateMemberRole;
    }
}
