package com.wilton.playground.common.file.domain;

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
            @Index(name = "resource_metadata_owner_idx", columnList = "owner_type, owner_entity_id"),
            @Index(name = "resource_metadata_cleanup_idx", columnList = "resource_status, created_date")
        })
public class ResourceMetadata extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "resource_metadata_seq_gen")
    @SequenceGenerator(name = "resource_metadata_seq_gen", sequenceName = "resource_metadata_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "owner_type")
    private ResourceOwnerType ownerType;

    @NotNull
    @Column(name = "owner_entity_id")
    private String ownerEntityId;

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
    @Column(name = "storage_type")
    private ResourceStorageType storageType; // if the file is stored locally or in S3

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

    public ResourceOwnerType getOwnerType() {
        return ownerType;
    }

    public void setOwnerType(ResourceOwnerType ownerType) {
        this.ownerType = ownerType;
    }

    public String getOwnerEntityId() {
        return ownerEntityId;
    }

    public void setOwnerEntityId(String ownerEntityId) {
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

    public ResourceStorageType getStorageType() {
        return storageType;
    }

    public void setStorageType(ResourceStorageType storageType) {
        this.storageType = storageType;
    }

    public ResourceStatus getResourceStatus() {
        return resourceStatus;
    }

    public void setResourceStatus(ResourceStatus resourceStatus) {
        this.resourceStatus = resourceStatus;
    }
}
