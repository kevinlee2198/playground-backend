package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ReportPart;
import com.wilton.playground.common.shared.ReportedLine;
import com.wilton.playground.common.shared.ReportedThing;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMedia;
import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.security.ShareTokens;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GamePlaces;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.ReportableGames;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.user.service.PersonDisplay;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReportableGamesImpl implements ReportableGames {

    private final GameRepository gameRepository;
    private final GameMediaRepository gameMediaRepository;
    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameService gameService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GamePlaces gamePlaces;

    @Autowired
    ReportableGamesImpl(
            GameRepository gameRepository,
            GameMediaRepository gameMediaRepository,
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameService gameService,
            GameOwnershipResolver gameOwnershipResolver,
            GamePlaces gamePlaces) {
        this.gameRepository = gameRepository;
        this.gameMediaRepository = gameMediaRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameService = gameService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gamePlaces = gamePlaces;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ReportedThing> lockGameForReport(Long gameId, String shareToken, PlaygroundPrincipal reader) {
        return gameRepository.findWithShareLockByIdInOrderByIdAsc(List.of(gameId)).stream()
                .findFirst()
                .filter(game -> isReadable(game, shareToken, reader))
                .map(game -> new ReportedThing(
                        gameOwnershipResolver.resolve(gameId).ownerId(), linesOf(game, reader), null));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ReportedThing> lockMediaForReport(
            Long gameMediaId, String shareToken, PlaygroundPrincipal reader, BlockedUserContext readersBlocks) {
        return gameMediaRepository
                .findWithShareLockById(gameMediaId)
                .filter(media -> !PersonDisplay.hides(media.getAddedBy().getId(), readersBlocks))
                .filter(media -> isReadable(media.getGame(), shareToken, reader))
                .map(media -> new ReportedThing(media.getAddedBy().getId(), linesOf(media), fileOf(media)));
    }

    private boolean isReadable(Game game, String shareToken, PlaygroundPrincipal reader) {
        return gameService.isReadable(game, reader, ShareTokens.matches(game.getShareToken(), shareToken));
    }

    private List<ReportedLine> linesOf(Game game, PlaygroundPrincipal reader) {
        List<Long> gameIds = List.of(game.getId());
        return Stream.of(
                        ReportedLine.of(ReportPart.DESCRIPTION, game.getDescription()),
                        ReportedLine.of(ReportPart.CANCEL_NOTE, game.getCancelNote()),
                        gameSideRepository.findByGame_IdInOrderBySideNumberAsc(gameIds).stream()
                                .flatMap(side -> ReportedLine.of(ReportPart.TEAM_NAME, side.getName())),
                        gameAthleteRepository.findByGame_IdOrderByIdAsc(game.getId()).stream()
                                .flatMap(athlete -> ReportedLine.of(
                                        ReportPart.GUEST_NAME,
                                        athlete.getPerson().getName())),
                        gamePlaces.placesOf(gameIds, reader).values().stream()
                                .map(PlaceDetails::name)
                                .flatMap(name -> ReportedLine.of(ReportPart.PLACE_NAME, name)))
                .flatMap(Function.identity())
                .toList();
    }

    private static List<ReportedLine> linesOf(GameMedia media) {
        return Stream.concat(
                        ReportedLine.of(ReportPart.TITLE, media.getTitle()),
                        ReportedLine.of(
                                ReportPart.ADDRESS, media.getSource() == MediaSource.UPLOAD ? null : media.getUrl()))
                .toList();
    }

    private static ReportedThing.File fileOf(GameMedia media) {
        ResourceMetadata file = media.getResource();
        return media.getSource() == MediaSource.UPLOAD && file != null
                ? new ReportedThing.File(file.getKey(), file.getFormat().mimeType())
                : null;
    }
}
