package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.GroupRole;

public interface GroupRoleRow {

    Long getGroupId();

    GroupRole getRole();
}
