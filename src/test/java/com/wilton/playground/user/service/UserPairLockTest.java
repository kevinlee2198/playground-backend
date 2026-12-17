package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.user.repository.UserBlockRepository;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class UserPairLockTest {

    @Mock
    private UserBlockRepository userBlockRepository;

    private UserPairLock userPairLock;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        userPairLock = new UserPairLock(userBlockRepository);
    }

    @Test
    void lock_normalizesTheOrder() {
        userPairLock.lock(7L, 3L);
        userPairLock.lock(3L, 7L);

        List<String[]> sent = sentKeys(2);
        assertThat(sent.get(0).length).isOne();
        assertThat(Arrays.equals(sent.get(0), sent.get(1)))
                .as("both orders send the same key")
                .isTrue();
    }

    @Test
    void lock_differentPairs_differentKeys() {
        userPairLock.lock(1L, 23L);
        userPairLock.lock(12L, 3L);

        List<String[]> sent = sentKeys(2);
        assertThat(Arrays.equals(sent.get(0), sent.get(1)))
                .as("pairs whose digits run together still get different keys")
                .isFalse();
    }

    @Test
    void lockAll_sendsEveryDistinctKeyInOneCall() {
        userPairLock.lock(1L, 2L);
        userPairLock.lock(3L, 1L);
        userPairLock.lockAll(1L, List.of(2L, 3L, 2L));

        List<String[]> sent = sentKeys(3);
        String[] all = sent.get(2);
        assertThat(all.length).as("one key per distinct pair").isEqualTo(2);
        assertThat(Set.of(all).equals(Set.of(sent.get(0)[0], sent.get(1)[0])))
                .as("the same keys as locking each pair alone")
                .isTrue();
    }

    private List<String[]> sentKeys(int calls) {
        ArgumentCaptor<String[]> keys = ArgumentCaptor.forClass(String[].class);
        verify(userBlockRepository, times(calls)).lockPairs(keys.capture());
        return keys.getAllValues();
    }
}
