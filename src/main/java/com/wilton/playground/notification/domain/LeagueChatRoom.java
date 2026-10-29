package com.wilton.playground.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import org.hibernate.annotations.DynamicUpdate;

// Message paths save the room only to bump lastModifiedDate; a full-row UPDATE would write a stale
// read_only_at (NULL) over a concurrent markReadOnly. Not inherited from the root, so set per subclass.
@Entity
@DynamicUpdate
@DiscriminatorValue("LEAGUE")
public class LeagueChatRoom extends ChatRoom {
    @Column(name = "league_id")
    private Long leagueId;

    public Long getLeagueId() {
        return leagueId;
    }

    public void setLeagueId(Long leagueId) {
        this.leagueId = leagueId;
    }
}
