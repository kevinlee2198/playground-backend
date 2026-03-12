package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.LivestreamProvider;
import com.wilton.playground.common.core.LivestreamStatus;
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
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Represents a livestream of a game
 */
@Entity
@Table(name = "livestream", uniqueConstraints = @UniqueConstraint(columnNames = {"game_id", "user_id"}))
public class Livestream extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "livestream_seq_gen")
    @SequenceGenerator(name = "livestream_seq_gen", sequenceName = "livestream_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private PlaygroundUser user;

    @Enumerated(EnumType.STRING)
    @NotNull
    @Column(name = "provider")
    private LivestreamProvider provider; // "twitch" or "youtube"

    @NotNull
    @Column(name = "title")
    private String title;

    @Column(name = "description", length = 500)
    private String description;

    @NotNull
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "stream_url")
    private URI streamUrl;

    @Enumerated(EnumType.STRING)
    @NotNull
    @Column(name = "status")
    private LivestreamStatus status;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Game getGame() {
        return game;
    }

    public void setGame(Game game) {
        this.game = game;
    }

    public PlaygroundUser getUser() {
        return user;
    }

    public void setUser(PlaygroundUser user) {
        this.user = user;
    }

    public void setProvider(LivestreamProvider provider) {
        this.provider = provider;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public LivestreamProvider getProvider() {
        return provider;
    }

    public URI getStreamUrl() {
        return streamUrl;
    }

    public void setStreamUrl(URI streamUrl) {
        this.streamUrl = streamUrl;
    }

    public LivestreamStatus getStatus() {
        return status;
    }

    public void setStatus(LivestreamStatus status) {
        this.status = status;
    }
}
