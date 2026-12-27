package com.wilton.playground.notification.repository;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class ChatMessageErasureInvariantsTest extends AbstractDataJpaTest {

    private static final long SENDER_ID = 81L;
    private static final Timestamp DELETED = Timestamp.from(Instant.parse("2026-01-01T00:00:00Z"));

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private long roomId;

    @BeforeEach
    void setUp() {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, locale) VALUES (?, 'erasure-sub', 'erasure', 'en')",
                SENDER_ID);
        roomId = jdbc.queryForObject(
                "INSERT INTO chat_room (name, room_type, last_message_date) VALUES ('room', 'GROUP', now()) RETURNING id",
                Long.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void textWithoutContent_thatIsNotDeleted_violatesCheck(String content) {
        assertThatThrownBy(() -> insert("TEXT", content, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("chk_chat_message_text_has_content");
    }

    @Test
    void deletedTextWithContent_violatesCheck() {
        assertThatThrownBy(() -> insert("TEXT", "still here", null, DELETED))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("chk_chat_message_deleted_is_erased");
    }

    @Test
    void deletedMediaWithCaption_violatesCheck() {
        assertThatThrownBy(() -> insert("MEDIA", null, "still here", DELETED))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("chk_chat_message_deleted_is_erased");
    }

    @Test
    void erasedDeletedMessages_andMediaWithoutCaption_areAllowed() {
        assertThatCode(() -> {
                    insert("TEXT", null, null, DELETED);
                    insert("MEDIA", null, null, DELETED);
                    insert("MEDIA", null, null, null);
                })
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void textWithoutContent_thatIsNotDeleted_failsBeanValidation(String content) {
        TextChatMessage message = textMessage(content, null);

        assertThatThrownBy(() -> {
                    entityManager.persist(message);
                    entityManager.flush();
                })
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("contentPresentUnlessDeleted")
                .hasMessageContaining("must not be empty");
    }

    @Test
    void deletedTextWithoutContent_passesBeanValidation() {
        TextChatMessage message = textMessage(null, Instant.now());

        assertThatCode(() -> {
                    entityManager.persist(message);
                    entityManager.flush();
                })
                .doesNotThrowAnyException();
    }

    private TextChatMessage textMessage(String content, Instant deletedDate) {
        TextChatMessage message = new TextChatMessage();
        message.setContent(content);
        message.setRoom(entityManager.getReference(ChatRoom.class, roomId));
        message.setSender(entityManager.getReference(PlaygroundUser.class, SENDER_ID));
        message.setDeletedDate(deletedDate);
        return message;
    }

    private void insert(String type, String content, String caption, Timestamp deletedDate) {
        jdbc.update(
                "INSERT INTO chat_message (room_id, sender_id, message_type, content, caption, deleted_date)"
                        + " VALUES (?, ?, ?, ?, ?, ?)",
                roomId,
                SENDER_ID,
                type,
                content,
                caption,
                deletedDate);
    }
}
