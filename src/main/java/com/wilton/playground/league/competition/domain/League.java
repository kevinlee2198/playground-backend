package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.InvitationOwner;
import com.wilton.playground.league.shared.domain.OwnerType;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "league")
@DiscriminatorValue("LEAGUE")
public class League extends Community implements InvitationOwner {

    @NotNull
    @Column(name = "organization_id")
    private Long organizationId;

    @NotNull
    @Column(name = "sport_type", updatable = false)
    @Enumerated(EnumType.STRING)
    private SportType sportType;

    @Column(name = "sport_subtype")
    private String sportSubtype;

    @NotNull
    @Column(name = "visibility")
    @Enumerated(EnumType.STRING)
    private LeagueVisibility visibility = LeagueVisibility.PUBLIC;

    @NotNull
    @Column(name = "timezone")
    private String timezone;

    @Column(name = "chat_room_id")
    private Long chatRoomId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "game_defaults", columnDefinition = "jsonb")
    private GameMetadataRequest gameDefaults;

    @Override
    public OwnerType getOwnerType() {
        return OwnerType.LEAGUE;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(Long organizationId) {
        this.organizationId = organizationId;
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

    public LeagueVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(LeagueVisibility visibility) {
        this.visibility = visibility;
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

    public GameMetadataRequest getGameDefaults() {
        return gameDefaults;
    }

    public void setGameDefaults(GameMetadataRequest gameDefaults) {
        this.gameDefaults = gameDefaults;
    }
}
