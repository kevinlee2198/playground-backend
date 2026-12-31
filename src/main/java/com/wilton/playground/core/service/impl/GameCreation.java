package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameCreation {

    private static final Logger log = LoggerFactory.getLogger(GameCreation.class);

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final GameMemberRepository gameMemberRepository;
    private final GameMetadataService gameMetadataService;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PlaceTimeZones placeTimeZones;
    private final GameReminderMarks gameReminderMarks;

    @Autowired
    GameCreation(
            EntityManager entityManager,
            GameRepository gameRepository,
            GameMemberRepository gameMemberRepository,
            GameMetadataService gameMetadataService,
            PlaygroundUserRepository playgroundUserRepository,
            PlaceTimeZones placeTimeZones,
            GameReminderMarks gameReminderMarks) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.gameMemberRepository = gameMemberRepository;
        this.gameMetadataService = gameMetadataService;
        this.playgroundUserRepository = playgroundUserRepository;
        this.placeTimeZones = placeTimeZones;
        this.gameReminderMarks = gameReminderMarks;
    }

    Game create(CreateGameRequest request, Long ownerId) {
        Place place = request.getPlace();
        String timeZone = placeTimeZones.zoneOf(place, request.getTimeZone());
        Instant startDate = TimeZones.momentOf(request.getLocalStart(), timeZone);

        Game gameToSave = new Game();
        gameToSave.setPlace(place);
        gameToSave.setTimeZone(timeZone);
        gameToSave.setStartDate(startDate);
        gameToSave.setEndDate(request.getDuration() == null ? null : startDate.plus(request.getDuration()));
        gameToSave.setSportType(request.getMetadata().sportType());
        gameToSave.setDescription(request.getDescription());
        gameToSave.setVisibility(request.getVisibility());
        gameToSave.setStatEntryMode(request.getSeasonId() == null ? request.getStatEntryMode() : null);
        gameToSave.setSeasonId(request.getSeasonId());
        gameToSave.setKind(request.getKind());
        gameToSave.setGroupId(request.getGroupId());
        gameToSave.setSourceSeriesId(request.getSourceSeriesId());
        gameToSave.setSourceOccurrenceDate(request.getSourceOccurrenceDate());
        gameToSave.setCreateRequestId(request.getRequestId());
        gameToSave.setPlaces(request.getPlaces());
        GameVisibilityChoices.requireAllowed(gameToSave, request.getVisibility());

        Game savedGame = gameRepository.save(gameToSave);

        if (ownerId != null) {
            GameMember ownerMember = new GameMember();
            ownerMember.setGame(savedGame);
            ownerMember.setUser(playgroundUserRepository.getReferenceById(ownerId));
            ownerMember.setRole(GameRole.OWNER);
            gameMemberRepository.save(ownerMember);
        }

        gameMetadataService.createGameMetadata(savedGame, request.getMetadata());

        gameRepository.flush();
        entityManager.refresh(savedGame);
        gameReminderMarks.gameMade(savedGame);
        log.info("Game {} created", savedGame.getId());
        return savedGame;
    }
}
