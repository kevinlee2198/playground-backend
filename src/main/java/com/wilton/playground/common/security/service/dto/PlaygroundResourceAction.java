package com.wilton.playground.common.security.service.dto;

import com.wilton.playground.common.util.EnumUtil;

public enum PlaygroundResourceAction {
    READ,
    READ_WHOLE_PLACE,
    READ_ANSWERS,
    ANSWER,
    BRING_GUEST,
    CREATE,
    UPDATE,
    SET_VISIBILITY,
    CHANGE_GROUP,
    DELETE,
    START,
    END,
    ADD,
    ADD_GAME,
    REMOVE,
    CONFIRM,
    ADD_USER,
    REMOVE_USER,
    PROMOTE,
    DEMOTE,
    TRANSFER,
    CHANGE_ROLE,
    LEAVE,
    SEND,
    MANAGE_EDITORS,
    SEND_INVITATION,
    CANCEL_INVITATION,
    REVOKE,
    ACCEPT,
    DECLINE,
    LIST,
    MOVE,
    MAKE_CAPTAIN,
    END_CAPTAINCY,
    INVITE,
    ARCHIVE,
    SET_STATUS,
    ENTER,
    REPORT,
    SETTLE,
    DISPUTE,
    WITHDRAW,
    DECIDE,
    REOPEN,
    FORFEIT,
    ADD_SKIP_DATE,
    REMOVE_SKIP_DATE,
    ALWAYS_IN;

    public static PlaygroundResourceAction fromStringIgnoreCase(String enumName) {
        return EnumUtil.valueOfIgnoreCase(PlaygroundResourceAction.class, enumName);
    }
}
