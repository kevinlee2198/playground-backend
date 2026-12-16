package com.wilton.playground.user.repository;

import java.time.Instant;

public interface PendingFollowRequestRow {

    Long getId();

    Long getRequesterId();

    Instant getCreatedDate();
}
