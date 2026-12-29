package com.wilton.playground.core.repository;

import com.wilton.playground.user.domain.PlaygroundUser;

public interface SideAccountRow {

    Long getSideId();

    PlaygroundUser getUser();
}
