package com.wilton.playground.core.controller.factory;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.service.GameMetadataService;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.stereotype.Component;

@Component
public class GameGraphQLDtoFactory {

    private final ConversionService conversionService;
    private final GameMetadataService gameMetadataService;

    @Autowired
    public GameGraphQLDtoFactory(ConversionService conversionService, GameMetadataService gameMetadataService) {
        this.conversionService = conversionService;
        this.gameMetadataService = gameMetadataService;
    }

    /**
     * Converts a single Game to a GameGraphQLDto, including participationType from metadata.
     */
    public GameGraphQLDto create(Game game) {
        GameGraphQLDto dto = conversionService.convert(game, GameGraphQLDto.class);
        dto.setParticipationType(gameMetadataService.getGameMetadata(game).getParticipationType());
        return dto;
    }

    /**
     * Converts a collection of games to a Map of game ID to GameGraphQLDto.
     * Groups by sport type, bulk-loads metadata, then converts and enriches.
     * Null-checks metadata in case authorization filtering excluded some games.
     * Returns an empty map for empty input.
     */
    public Map<Long, GameGraphQLDto> createMap(Collection<Game> games) {
        if (games.isEmpty()) {
            return Map.of();
        }

        Map<Long, GameGraphQLDto> result = new HashMap<>();

        games.stream()
                .collect(Collectors.groupingBy(Game::getSportType))
                .forEach((SportType sportType, List<Game> gamesForSport) -> {
                    Set<Long> gameIds = gamesForSport.stream().map(Game::getId).collect(Collectors.toSet());
                    Scrollable scrollable = Scrollable.ofSize(gameIds.size());
                    Map<Long, GameMetadataEntity> metadataById =
                            gameMetadataService.getGameMetadata(gameIds, sportType, scrollable).getContent().stream()
                                    .collect(Collectors.toMap(GameMetadataEntity::getId, Function.identity()));

                    for (Game game : gamesForSport) {
                        GameGraphQLDto dto = conversionService.convert(game, GameGraphQLDto.class);
                        GameMetadataEntity metadata = metadataById.get(game.getId());
                        if (metadata != null) {
                            dto.setParticipationType(metadata.getParticipationType());
                        }
                        result.put(game.getId(), dto);
                    }
                });

        return result;
    }
}
