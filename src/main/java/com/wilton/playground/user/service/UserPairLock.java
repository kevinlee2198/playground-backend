package com.wilton.playground.user.service;

import com.wilton.playground.common.repository.AdvisoryLock;
import java.util.Collection;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class UserPairLock {

    private final AdvisoryLock advisoryLock;

    @Autowired
    public UserPairLock(AdvisoryLock advisoryLock) {
        this.advisoryLock = advisoryLock;
    }

    public void lock(Long userId, Long otherUserId) {
        advisoryLock.lock(List.of(key(userId, otherUserId)));
    }

    public void lockAll(Long userId, Collection<Long> otherUserIds) {
        advisoryLock.lock(otherUserIds.stream()
                .map(otherUserId -> key(userId, otherUserId))
                .toList());
    }

    private static String key(Long userId, Long otherUserId) {
        return "user-pair:" + Math.min(userId, otherUserId) + ":" + Math.max(userId, otherUserId);
    }
}
