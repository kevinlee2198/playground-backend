package com.wilton.playground.league.casual.domain;

import com.wilton.playground.common.shared.SportType;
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

@Entity
@Table(name = "casual_group")
@DiscriminatorValue("GROUP")
public class Group extends Community implements InvitationOwner {

    @Column(name = "sport_type")
    @Enumerated(EnumType.STRING)
    private SportType sportType;

    @Column(name = "sport_subtype")
    private String sportSubtype;

    @NotNull
    @Column(name = "timezone")
    private String timezone;

    @Column(name = "chat_room_id")
    private Long chatRoomId;

    @Override
    public OwnerType getOwnerType() {
        return OwnerType.GROUP;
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
}
