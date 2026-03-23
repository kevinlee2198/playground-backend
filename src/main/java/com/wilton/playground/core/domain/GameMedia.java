package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;
import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.file.domain.ResourceMetadata;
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
import java.time.Instant;
import java.util.Optional;

@Entity
@Table(
        name = "game_media",
        indexes = {
            @Index(name = "game_media_game_id_idx", columnList = "game_id"),
            @Index(name = "game_media_game_type_idx", columnList = "game_id, media_type")
        })
public class GameMedia extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_media_seq_gen")
    @SequenceGenerator(name = "game_media_seq_gen", sequenceName = "game_media_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private PlaygroundUser addedBy;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "media_type")
    private MediaType type;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "media_source")
    private MediaSource source;

    @NotNull
    @Column(name = "url", length = 2048)
    private String url;

    @Column(name = "embed_url")
    private String embedUrl;

    @Column(name = "embed_width")
    private Integer embedWidth;

    @Column(name = "embed_height")
    private Integer embedHeight;

    @Column(name = "thumbnail_url")
    private String thumbnailUrl;

    @Column(name = "title")
    private String title;

    @Column(name = "description")
    private String description;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resource_id")
    private ResourceMetadata resource;

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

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

    public PlaygroundUser getAddedBy() {
        return addedBy;
    }

    public void setAddedBy(PlaygroundUser addedBy) {
        this.addedBy = addedBy;
    }

    public MediaType getType() {
        return type;
    }

    public void setType(MediaType type) {
        this.type = type;
    }

    public MediaSource getSource() {
        return source;
    }

    public void setSource(MediaSource source) {
        this.source = source;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public Optional<String> getEmbedUrl() {
        return Optional.ofNullable(embedUrl);
    }

    public void setEmbedUrl(String embedUrl) {
        this.embedUrl = embedUrl;
    }

    public Optional<Integer> getEmbedWidth() {
        return Optional.ofNullable(embedWidth);
    }

    public void setEmbedWidth(Integer embedWidth) {
        this.embedWidth = embedWidth;
    }

    public Optional<Integer> getEmbedHeight() {
        return Optional.ofNullable(embedHeight);
    }

    public void setEmbedHeight(Integer embedHeight) {
        this.embedHeight = embedHeight;
    }

    public Optional<String> getThumbnailUrl() {
        return Optional.ofNullable(thumbnailUrl);
    }

    public void setThumbnailUrl(String thumbnailUrl) {
        this.thumbnailUrl = thumbnailUrl;
    }

    public Optional<String> getTitle() {
        return Optional.ofNullable(title);
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Optional<String> getDescription() {
        return Optional.ofNullable(description);
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Optional<ResourceMetadata> getResource() {
        return Optional.ofNullable(resource);
    }

    public void setResource(ResourceMetadata resource) {
        this.resource = resource;
    }

    public Optional<Instant> getLastHeartbeatAt() {
        return Optional.ofNullable(lastHeartbeatAt);
    }

    public void setLastHeartbeatAt(Instant lastHeartbeatAt) {
        this.lastHeartbeatAt = lastHeartbeatAt;
    }
}
