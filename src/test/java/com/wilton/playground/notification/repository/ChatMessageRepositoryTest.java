package com.wilton.playground.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ChatMessageRepositoryTest extends AbstractDataJpaTest {

    private static final long SENDER_ID = 82L;
    private static final Timestamp DELETED = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private long roomId;

    @BeforeEach
    void setUp() {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, locale) VALUES (?, 'live-ids-sub', 'liveids', 'en')",
                SENDER_ID);
        roomId = jdbc.queryForObject(
                "INSERT INTO chat_room (name, room_type) VALUES ('room', 'GROUP') RETURNING id", Long.class);
    }

    @Test
    void findLiveMediaMessageIds_answersOnlyMediaMessagesThatAreNotDeleted() {
        long liveMedia = insert("MEDIA", null, null);
        long deletedMedia = insert("MEDIA", null, DELETED);
        long liveText = insert("TEXT", "hello", null);
        long deletedText = insert("TEXT", null, DELETED);
        long missing = Math.max(Math.max(liveMedia, deletedMedia), Math.max(liveText, deletedText)) + 1000;

        assertThat(chatMessageRepository.findLiveMediaMessageIds(
                        List.of(liveMedia, deletedMedia, liveText, deletedText, missing)))
                .containsExactly(liveMedia);
    }

    private long insert(String type, String content, Timestamp deletedDate) {
        return jdbc.queryForObject(
                "INSERT INTO chat_message (room_id, sender_id, message_type, content, deleted_date)"
                        + " VALUES (?, ?, ?, ?, ?) RETURNING id",
                Long.class,
                roomId,
                SENDER_ID,
                type,
                content,
                deletedDate);
    }
}
