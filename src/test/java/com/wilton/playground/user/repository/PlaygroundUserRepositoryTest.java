package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

class PlaygroundUserRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private PlaygroundUserRepository users;

    @Autowired
    private TestEntityManager entityManager;

    @Nested
    class ReleaseUsernameHeldByAnother {

        private Long holderId;
        private Instant lastChange;

        @BeforeEach
        void setUp() {
            PlaygroundUser holder = TestConstants.playgroundUser(null, "holder");
            holder.setUsername("the_name");
            holderId = entityManager.persistFlushFind(holder).getId();
            lastChange = entityManager.find(PlaygroundUser.class, holderId).getLastModifiedDate();
        }

        @Test
        void anotherSubjectWithATokenAsNewAsTheLastChange_leavesAPlaceholder_andTheDateOfTheLastChange() {
            users.releaseUsernameHeldByAnother("the_name", "other", lastChange, "former-1a2b3c4d");

            entityManager.clear();
            PlaygroundUser holder = users.findById(holderId).orElseThrow();
            assertThat(holder.getUsername()).isEqualTo("former-1a2b3c4d");
            assertThat(holder.getLastModifiedDate()).isEqualTo(lastChange);
        }

        @Test
        void tokenOlderThanTheLastChange_takesNothing() {
            assertKept("the_name", "other", lastChange.minusMillis(1));
        }

        @Test
        void theHoldersOwnSubject_takesNothing() {
            assertKept("the_name", "holder", lastChange);
        }

        @Test
        void aNameThatIsNotExactlyTheSame_takesNothing() {
            assertKept("The_Name", "other", lastChange);
        }

        @Test
        void aTokenWithoutAUsername_takesNothing() {
            assertKept(null, "other", lastChange);
        }

        private void assertKept(String username, String keycloakSub, Instant issuedAt) {
            users.releaseUsernameHeldByAnother(username, keycloakSub, issuedAt, "former-1a2b3c4d");

            entityManager.clear();
            assertThat(users.findById(holderId).orElseThrow().getUsername()).isEqualTo("the_name");
        }
    }
}
