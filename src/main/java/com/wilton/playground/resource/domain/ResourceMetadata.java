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

    @NotNull
    @Column(name = "owner_entity_id")
    private Long ownerEntityId;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private PlaygroundUser user;

    @NotNull
    @Column(name = "key")
    private String key;

    @Column(name = "size")
    private long size;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "format")
    private FileFormat format;

    @NotNull
    @Enumerated(value = EnumType.STRING)
    @Column(name = "resource_status")
    private ResourceStatus resourceStatus;

    @Column(name = "upload_id")
    private String uploadId;

    @Column(name = "part_size")
    private Long partSize;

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

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    /**
     * Where the uploader's browser puts the file. A file sent at once waits apart from {@link #getKey()}, because it
     * may still say where a photo was taken: no download link may point there, and a storage rule expires that prefix.
     * A video sent in parts goes straight to its {@link #getKey()}.
     */
    public String incomingKey() {
        return isSentInParts() ? key : "incoming/" + key;
    }

    public boolean isSentInParts() {
        return uploadId != null;
    }

    public void sendInParts(String uploadId, long partSize) {
        this.uploadId = uploadId;
        this.partSize = partSize;
    }

    public String getUploadId() {
        return uploadId;
    }

    public Long getPartSize() {
        return partSize;
    }

    public boolean hasPart(int partNumber) {
        return partNumber >= 1 && startOfPart(partNumber) < size;
    }

    public long lengthOfPart(int partNumber) {
        return Math.min(partSize, size - startOfPart(partNumber));
    }

    private long startOfPart(int partNumber) {
        return (partNumber - 1) * partSize;
    }

    public long getSize() {
        return size;
    }

    public void setSize(long size) {
        this.size = size;
    }

    public FileFormat getFormat() {
        return format;
    }

    public void setFormat(FileFormat format) {
        this.format = format;
    }

    public ResourceStatus getResourceStatus() {
        return resourceStatus;
    }

    public void setResourceStatus(ResourceStatus resourceStatus) {
        this.resourceStatus = resourceStatus;
    }
}
