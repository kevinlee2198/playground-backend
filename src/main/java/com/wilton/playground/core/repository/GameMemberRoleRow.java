package com.wilton.playground.core.repository;

import com.wilton.playground.common.shared.GameRole;

public interface GameMemberRoleRow {

    Long getUserId();

    GameRole getRole();
}
