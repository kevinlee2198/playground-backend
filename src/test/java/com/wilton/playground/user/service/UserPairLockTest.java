package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.repository.AdvisoryLock;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class UserPairLockTest {

    @Mock
    private AdvisoryLock advisoryLock;

    @Captor
    private ArgumentCaptor<Collection<String>> names;

    private UserPairLock userPairLock;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        userPairLock = new UserPairLock(advisoryLock);
    }

    @Test
    void lock_normalizesTheOrder() {
        userPairLock.lock(7L, 3L);
        userPairLock.lock(3L, 7L);

        List<Collection<String>> sent = sentNames(2);
        assertThat(sent.get(0).equals(List.of("user-pair:3:7")))
                .as("the name says what it locks, lower id first")
                .isTrue();
        assertThat(sent.get(0).equals(sent.get(1)))
                .as("both orders send the same name")
                .isTrue();
    }

    @Test
    void lock_differentPairs_differentNames() {
        userPairLock.lock(1L, 23L);
        userPairLock.lock(12L, 3L);

        List<Collection<String>> sent = sentNames(2);
        assertThat(sent.get(0).equals(sent.get(1)))
                .as("pairs whose digits run together still get different names")
                .isFalse();
    }

    @Test
    void lockAll_sendsEveryPairsNameInOneCall() {
        userPairLock.lock(1L, 2L);
        userPairLock.lock(3L, 1L);
        userPairLock.lockAll(1L, List.of(2L, 3L));

        List<Collection<String>> sent = sentNames(3);
        Collection<String> all = sent.get(2);
        assertThat(all.size()).as("one name per pair").isEqualTo(2);
        assertThat(Set.copyOf(all)
                        .equals(Set.of(
                                sent.get(0).iterator().next(),
                                sent.get(1).iterator().next())))
                .as("the same names as locking each pair alone")
                .isTrue();
    }

    private List<Collection<String>> sentNames(int calls) {
        verify(advisoryLock, times(calls)).lock(names.capture());
        return names.getAllValues();
    }
}
