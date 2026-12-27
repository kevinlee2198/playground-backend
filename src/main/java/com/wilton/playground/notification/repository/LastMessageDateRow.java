package com.wilton.playground.notification.repository;

import java.time.Instant;

public interface LastMessageDateRow {

    Instant getPrevious();

    Instant getCurrent();
}
