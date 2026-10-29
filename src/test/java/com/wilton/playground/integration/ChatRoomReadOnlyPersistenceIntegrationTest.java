package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatRoomService;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Persistence guarantees of the read-only flag: a stale writer (send / edit / delete saving the room to
 * bump {@code lastModifiedDate}) must not write {@code read_only_at} back to NULL, and marking a room
 * read-only must not move it up the members' chat lists.
 */
class ChatRoomReadOnlyPersistenceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ChatRoomRepository chatRoomRepository;

    @Autowired
    private ChatRoomService chatRoomService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void staleRoomSave_doesNotOverwriteConcurrentReadOnlyMark() {
        Long chatRoomId = groupChatRoomId("ro-stale-admin");
        TransactionTemplate stale = new TransactionTemplate(transactionManager);
        TransactionTemplate separate = new TransactionTemplate(transactionManager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        stale.executeWithoutResult(status -> {
            ChatRoom room = chatRoomRepository.findById(chatRoomId).orElseThrow();
            assertThat(room.getReadOnlyAt()).isNull();

            separate.executeWithoutResult(inner -> chatRoomService.markReadOnly(chatRoomId));

            room.setLastModifiedDate(Instant.now());
            chatRoomRepository.save(room);
        });

        assertThat(readOnlyAt(chatRoomId)).isNotNull();
    }

    @Test
    void markReadOnly_keepsLastModifiedDateAndFirstTimestamp() {
        Long chatRoomId = groupChatRoomId("ro-bump-admin");
        Timestamp modifiedBefore = lastModifiedDate(chatRoomId);

        chatRoomService.markReadOnly(chatRoomId);
        Timestamp firstReadOnlyAt = readOnlyAt(chatRoomId);
        chatRoomService.markReadOnly(chatRoomId);

        assertThat(firstReadOnlyAt).isNotNull();
        assertThat(readOnlyAt(chatRoomId)).isEqualTo(firstReadOnlyAt);
        assertThat(lastModifiedDate(chatRoomId)).isEqualTo(modifiedBefore);
    }

    private Long groupChatRoomId(String sub) {
        HttpGraphQlTester admin = authenticatedTester(sub);
        provisionUser(admin);
        Long groupId = Long.parseLong(admin.document("""
                        mutation {
                          createGroup(input: { name: "Persistence Group", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get());
        return jdbcTemplate.queryForObject("SELECT chat_room_id FROM casual_group WHERE id = ?", Long.class, groupId);
    }

    private Timestamp readOnlyAt(Long chatRoomId) {
        return jdbcTemplate.queryForObject(
                "SELECT read_only_at FROM chat_room WHERE id = ?", Timestamp.class, chatRoomId);
    }

    private Timestamp lastModifiedDate(Long chatRoomId) {
        return jdbcTemplate.queryForObject(
                "SELECT last_modified_date FROM chat_room WHERE id = ?", Timestamp.class, chatRoomId);
    }
}
