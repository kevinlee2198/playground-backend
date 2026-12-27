package com.wilton.playground.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.notification.domain.CasualGroupChatRoom;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.metamodel.MappingMetamodel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class ChatRoomReadOnlyInvariantsTest extends AbstractDataJpaTest {

    private static final Set<String> NEVER_READ_ONLY_ROOM_TYPES = Set.of("DIRECT_MESSAGE", "GROUP");

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void everyChatRoomTypeThatCanBeReadOnly_hasDynamicUpdate() {
        MappingMetamodel metamodel =
                entityManagerFactory.unwrap(SessionFactoryImplementor.class).getMappingMetamodel();
        List<Class<?>> readOnlyCapable = entityManagerFactory.getMetamodel().getEntities().stream()
                .<Class<?>>map(EntityType::getJavaType)
                .filter(t -> ChatRoom.class.isAssignableFrom(t) && !Modifier.isAbstract(t.getModifiers()))
                .filter(t -> !NEVER_READ_ONLY_ROOM_TYPES.contains(discriminatorValueOf(t)))
                .toList();

        assertThat(readOnlyCapable).contains(LeagueChatRoom.class, CasualGroupChatRoom.class);
        // Runtime binding, not annotation presence: @DynamicUpdate is not inherited from the root.
        assertThat(readOnlyCapable)
                .allSatisfy(t -> assertThat(metamodel.getEntityDescriptor(t).isDynamicUpdate())
                        .as(t.getSimpleName())
                        .isTrue());
    }

    private static String discriminatorValueOf(Class<?> roomType) {
        DiscriminatorValue discriminator = roomType.getAnnotation(DiscriminatorValue.class);
        assertThat(discriminator)
                .as("%s must declare @DiscriminatorValue", roomType.getSimpleName())
                .isNotNull();
        return discriminator.value();
    }

    @ParameterizedTest
    @ValueSource(strings = {"DIRECT_MESSAGE", "GROUP"})
    void readOnlyAt_onRoomTypeThatCannotBeArchived_violatesCheck(String roomType) {
        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO chat_room (name, room_type, last_message_date, read_only_at) VALUES ('room', ?, now(), now())",
                        roomType))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("chat_room_read_only_by_type");
    }
}
