package com.wilton.playground.common.domain;

import jakarta.persistence.MappedSuperclass;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.LastModifiedBy;

/**
 * Abstract class for entities that audit created and modified dates and created by and modified by
 */
@MappedSuperclass
public abstract class AbstractAuditingEntity<T> extends AbstractTimestampAuditingEntity<T> {
    @CreatedBy
    private String createdBy;

    @LastModifiedBy
    private String modifiedBy;

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public String getModifiedBy() {
        return modifiedBy;
    }

    public void setModifiedBy(String modifiedBy) {
        this.modifiedBy = modifiedBy;
    }
}

