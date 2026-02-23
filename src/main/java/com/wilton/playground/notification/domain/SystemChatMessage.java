package com.wilton.playground.notification.domain;

import com.wilton.playground.common.domain.EntityAttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.NotNull;
import java.util.HashMap;
import java.util.Map;

@Entity
@DiscriminatorValue("SYSTEM")
public class SystemChatMessage extends ChatMessage {
    @NotNull
    @Column(name = "system_message_type")
    @Enumerated(value = EnumType.STRING)
    private SystemChatMessageType systemMessageType;

    @Convert(converter = EntityAttributeConverter.class)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private Map<String, Object> metadata = new HashMap<>();

    public SystemChatMessageType getSystemMessageType() {
        return systemMessageType;
    }

    public void setSystemMessageType(SystemChatMessageType systemMessageType) {
        this.systemMessageType = systemMessageType;
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata;
    }
}
