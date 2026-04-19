package com.wilton.playground.league.casual.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.shared.SportType;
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
import java.util.Optional;

@Entity
@Table(name = "casual_group")
public class Group extends AbstractAuditingEntity<Long> implements InvitationOwner {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "casual_group_seq_gen")
    @SequenceGenerator(name = "casual_group_seq_gen", sequenceName = "casual_group_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "slug")
    private String slug;

    @NotNull
    @Column(name = "name")
    private String name;

    @Column(name = "sport_type")
    @Enumerated(EnumType.STRING)
    private SportType sportType;

    @Column(name = "sport_subtype")
    private String sportSubtype;

    @Column(name = "description")
    private String description;

    @NotNull
    @Column(name = "visibility")
    @Enumerated(EnumType.STRING)
    private GroupVisibility visibility = GroupVisibility.UNLISTED;

    @NotNull
    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    private GroupStatus status = GroupStatus.ACTIVE;

    @NotNull
    @Column(name = "timezone")
    private String timezone;

    @NotNull
    @Column(name = "chat_room_id")
    private Long chatRoomId;

    @Column(name = "logo_resource_id")
    private Long logoResourceId;

    @NotNull
    @Column(name = "created_by_id")
    private Long createdByUserId;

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
        return OwnerType.GROUP;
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

    public Optional<SportType> getSportType() {
        return Optional.ofNullable(sportType);
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public Optional<String> getSportSubtype() {
        return Optional.ofNullable(sportSubtype);
    }

    public void setSportSubtype(String sportSubtype) {
        this.sportSubtype = sportSubtype;
    }

    public Optional<String> getDescription() {
        return Optional.ofNullable(description);
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public GroupVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(GroupVisibility visibility) {
        this.visibility = visibility;
    }

    public GroupStatus getStatus() {
        return status;
    }

    public void setStatus(GroupStatus status) {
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

    public Optional<Long> getLogoResourceId() {
        return Optional.ofNullable(logoResourceId);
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
}
