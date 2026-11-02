package com.wilton.playground.resource.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

@Entity
@Table(
        name = "resource_metadata",
        indexes = {
            @Index(name = "resource_metadata_owner_idx", columnList = "purpose, owner_entity_id"),
            @Index(name = "resource_metadata_cleanup_idx", columnList = "resource_status, created_date"),
            @Index(name = "resource_metadata_user_idx", columnList = "user_id")
        })
public class ResourceMetadata extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "resource_metadata_seq_gen")
    @SequenceGenerator(name = "resource_metadata_seq_gen", sequenceName = "resource_metadata_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "purpose")
    private UploadPurpose purpose;

    /**
     * USER_PROFILE_PICTURE: user id. GAME_MEDIA: game id. CHAT_MEDIA: chat room id while REQUESTED, chat message id
     * once PERMANENT, so any CHAT_MEDIA read must filter on status. Logos: league, group or organization id.
     */
    @NotNull
    @Column(name = "owner_entity_id")
    private Long ownerEntityId;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private PlaygroundUser user;

    @NotNull
    @Column(name = "filename")
    private String filename;

    @NotNull
    @Column(name = "key")
    private String key; // also known as the file uri

    @Column(name = "size")
    private long size;

    @NotEmpty
    @Column(name = "mime_type")
    private String mimeType;

    @NotNull
    @Enumerated(value = EnumType.STRING)
    @Column(name = "resource_status")
    private ResourceStatus resourceStatus; // when creating S3 file, set to temp after generating the presigned URL

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public UploadPurpose getPurpose() {
        return purpose;
    }

    public void setPurpose(UploadPurpose purpose) {
        this.purpose = purpose;
    }

    public Long getOwnerEntityId() {
        return ownerEntityId;
    }

    public void setOwnerEntityId(Long ownerEntityId) {
        this.ownerEntityId = ownerEntityId;
    }

    public PlaygroundUser getUser() {
        return user;
    }

    public void setUser(PlaygroundUser user) {
        this.user = user;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public long getSize() {
        return size;
    }

    public void setSize(long size) {
        this.size = size;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public ResourceStatus getResourceStatus() {
        return resourceStatus;
    }

    public void setResourceStatus(ResourceStatus resourceStatus) {
        this.resourceStatus = resourceStatus;
    }
}
