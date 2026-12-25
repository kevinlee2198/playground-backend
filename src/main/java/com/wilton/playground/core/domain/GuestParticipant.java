package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

@Entity
@Table(name = "guest_participant")
public class GuestParticipant extends AbstractAuditingEntity<Long> {

    public static final int MAX_DISPLAY_NAME_LENGTH = 50;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "guest_participant_seq_gen")
    @SequenceGenerator(name = "guest_participant_seq_gen", sequenceName = "guest_participant_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "added_by_user_id", nullable = false)
    private Long addedByUserId;

    @Column(name = "source", nullable = false)
    @Enumerated(value = EnumType.STRING)
    private GuestSource source = GuestSource.ORGANIZER;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public Long getAddedByUserId() {
        return addedByUserId;
    }

    public void setAddedByUserId(Long addedByUserId) {
        this.addedByUserId = addedByUserId;
    }

    public GuestSource getSource() {
        return source;
    }

    public void setSource(GuestSource source) {
        this.source = source;
    }
}
