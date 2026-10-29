package com.wilton.playground.common.security.service.dto;

import com.wilton.playground.common.util.EnumUtil;

public enum PlaygroundResourceAction {
    READ,
    CREATE,
    UPDATE,
    DELETE,
    START,
    END,
    CANCEL,
    ADD,
    REMOVE,
    CONFIRM,
    ADD_USER,
    REMOVE_USER,
    PROMOTE,
    DEMOTE,
    TRANSFER,
    LEAVE,
    SEND,
    ADD_EDITOR,
    REMOVE_EDITOR,
    TRANSFER_OWNERSHIP,
    SEND_INVITATION,
    CANCEL_INVITATION,
    HEARTBEAT,
    REVOKE,
    ACCEPT,
    DECLINE,
    REDEEM,
    LIST,
    LIST_DEPARTED,
    ARCHIVE,
    SET_STATUS,
    REPORT,
    DISPUTE,
    VOID,
    MATERIALIZE,
    ADD_SKIP_DATE,
    REMOVE_SKIP_DATE,
    RSVP,
    WITHDRAW_RSVP,
    STANDING_RSVP;

    public static PlaygroundResourceAction fromStringIgnoreCase(String enumName) {
        return EnumUtil.valueOfIgnoreCase(PlaygroundResourceAction.class, enumName);
    }
}
