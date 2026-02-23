package com.wilton.playground.notification.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.domain.JsonbAttributeConverter;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

@Entity
@Table(name = "notification")
public class Notification extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "notification_seq_gen")
    @SequenceGenerator(name = "notification_seq_gen", sequenceName = "notification_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", updatable = false)
    private PlaygroundUser user;

    @NotNull
    @Column(name = "template")
    @Enumerated(value = EnumType.STRING)
    private NotificationTemplate template;

    @Convert(converter = JsonbAttributeConverter.class)
    @Column(name = "token_map", columnDefinition = "jsonb")
    private Map<String, Object> tokenMap;

    @Column(name = "is_read")
    private boolean isRead;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public PlaygroundUser getUser() {
        return user;
    }

    public void setUser(PlaygroundUser user) {
        this.user = user;
    }

    public NotificationTemplate getTemplate() {
        return template;
    }

    public void setTemplate(NotificationTemplate template) {
        this.template = template;
    }

    public Map<String, Object> getTokenMap() {
        return tokenMap;
    }

    public void setTokenMap(Map<String, Object> tokenMap) {
        this.tokenMap = tokenMap;
    }

    public boolean isRead() {
        return isRead;
    }

    public void setRead(boolean read) {
        this.isRead = read;
    }

    public void read() {
        setRead(true);
    }
}
