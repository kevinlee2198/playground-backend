package com.wilton.playground.user.service;

import com.wilton.playground.user.repository.UserBlockRepository;
import java.util.Collection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class UserPairLock {

    private final UserBlockRepository userBlockRepository;

    @Autowired
    public UserPairLock(UserBlockRepository userBlockRepository) {
        this.userBlockRepository = userBlockRepository;
    }

    public void lock(Long userId, Long otherUserId) {
        userBlockRepository.lockPairs(new String[] {key(userId, otherUserId)});
    }

    public void lockAll(Long userId, Collection<Long> otherUserIds) {
        String[] keys = otherUserIds.stream()
                .map(otherUserId -> key(userId, otherUserId))
                .distinct()
                .toArray(String[]::new);
        userBlockRepository.lockPairs(keys);
    }

    private static String key(Long userId, Long otherUserId) {
        return "user-pair:" + Math.min(userId, otherUserId) + ":" + Math.max(userId, otherUserId);
    }
}
