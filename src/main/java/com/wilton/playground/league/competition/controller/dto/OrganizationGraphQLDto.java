package com.wilton.playground.league.competition.controller.dto;

import java.time.Instant;

public class OrganizationGraphQLDto {
    private Long id;
    private String slug;
    private String name;
    private String description;
    private Long logoResourceId;
    private Instant archivedAt;
    private Long createdByUserId;
    private Long version;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Long getLogoResourceId() {
        return logoResourceId;
    }

    public void setLogoResourceId(Long logoResourceId) {
        this.logoResourceId = logoResourceId;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public void setArchivedAt(Instant archivedAt) {
        this.archivedAt = archivedAt;
    }

    public Long getCreatedByUserId() {
        return createdByUserId;
    }

    public void setCreatedByUserId(Long createdByUserId) {
        this.createdByUserId = createdByUserId;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
