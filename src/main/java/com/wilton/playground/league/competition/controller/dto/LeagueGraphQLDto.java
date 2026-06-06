package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.service.dto.LeagueGameDefaults;

public class LeagueGraphQLDto {
    private Long id;
    private Long organizationId;
    private String slug;
    private String name;
    private SportType sportType;
    private String sportSubtype;
    private String description;
    private LeagueVisibility visibility;
    private LeagueStatus status;
    private String timezone;
    private Long chatRoomId;
    private Long logoResourceId;
    private Long createdByUserId;
    private Long version;
    // Carried from the entity so the gameDefaults field resolver can render the GameMetadata union
    // without re-fetching the League. Non-null for any league created through the API.
    private LeagueGameDefaults gameDefaults;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(Long organizationId) {
        this.organizationId = organizationId;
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

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public String getSportSubtype() {
        return sportSubtype;
    }

    public void setSportSubtype(String sportSubtype) {
        this.sportSubtype = sportSubtype;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public LeagueVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(LeagueVisibility visibility) {
        this.visibility = visibility;
    }

    public LeagueStatus getStatus() {
        return status;
    }

    public void setStatus(LeagueStatus status) {
        this.status = status;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public Long getChatRoomId() {
        return chatRoomId;
    }

    public void setChatRoomId(Long chatRoomId) {
        this.chatRoomId = chatRoomId;
    }

    public Long getLogoResourceId() {
        return logoResourceId;
    }

    public void setLogoResourceId(Long logoResourceId) {
        this.logoResourceId = logoResourceId;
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

    public LeagueGameDefaults getGameDefaults() {
        return gameDefaults;
    }

    public void setGameDefaults(LeagueGameDefaults gameDefaults) {
        this.gameDefaults = gameDefaults;
    }
}
