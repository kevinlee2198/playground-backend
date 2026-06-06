package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.service.dto.LeagueGameDefaults;
import com.wilton.playground.league.shared.domain.InvitationOwner;
import com.wilton.playground.league.shared.domain.OwnerType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "league")
public class League extends AbstractAuditingEntity<Long> implements InvitationOwner {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "league_seq_gen")
    @SequenceGenerator(name = "league_seq_gen", sequenceName = "league_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "organization_id")
    private Long organizationId;

    @NotNull
    @Column(name = "slug")
    private String slug;

    @NotNull
    @Column(name = "name")
    private String name;

    @NotNull
    @Column(name = "sport_type", updatable = false)
    @Enumerated(EnumType.STRING)
    private SportType sportType;

    @Column(name = "sport_subtype")
    private String sportSubtype;

    @Column(name = "description")
    private String description;

    @NotNull
    @Column(name = "visibility")
    @Enumerated(EnumType.STRING)
    private LeagueVisibility visibility = LeagueVisibility.PUBLIC;

    @NotNull
    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    private LeagueStatus status = LeagueStatus.ACTIVE;

    @NotNull
    @Column(name = "timezone")
    private String timezone;

    /**
     * Set atomically during {@code LeagueService.createLeague} — nullable in the DB only for the
     * single-transaction ordering (League insert → ChatRoom insert → UPDATE League.chat_room_id).
     * After create, application logic treats this as immutable and non-null.
     */
    @Column(name = "chat_room_id")
    private Long chatRoomId;

    @Column(name = "logo_resource_id")
    private Long logoResourceId;

    @NotNull
    @Column(name = "created_by_id")
    private Long createdByUserId;

    /**
     * Sport-format defaults applied to every Game scheduled in this league. {@code createLeague}
     * requires defaults for every league, so this is non-null for any league created through the
     * API; the null branch downstream is defensive only. Stored as JSONB; property names within
     * the blob are snake_case because Spring's {@code SNAKE_CASE} naming strategy applies to the
     * shared ObjectMapper used by Hibernate's JSONB FormatMapper.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "game_defaults", columnDefinition = "jsonb")
    private LeagueGameDefaults gameDefaults;

    @Version
    @Column(name = "version")
    private Long version;

    @Override
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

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

    public LeagueGameDefaults getGameDefaults() {
        return gameDefaults;
    }

    public void setGameDefaults(LeagueGameDefaults gameDefaults) {
        this.gameDefaults = gameDefaults;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
