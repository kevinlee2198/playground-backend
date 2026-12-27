package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateGameInputGraphQLDtoToCreateGameRequest
        implements Converter<CreateGameInputGraphQLDto, CreateGameRequest> {
    @Override
    public CreateGameRequest convert(CreateGameInputGraphQLDto source) {
        CreateGameRequest destination = new CreateGameRequest();
        LocationInputGraphQlDtoToLocation locationConverter = new LocationInputGraphQlDtoToLocation();
        if (source.baseball() != null) {
            destination.setRequestId(source.baseball().requestId());
            destination.setSportType(SportType.BASEBALL);
            destination.setLocalStart(source.baseball().localStart());
            destination.setTimeZone(source.baseball().timeZone());
            destination.setDescription(source.baseball().description());
            destination.setMetadata(
                    new BaseballGameMetadataRequest(source.baseball().metadata().innings()));
            if (source.baseball().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.baseball().location()));
            }
            applyGameSettings(
                    destination,
                    source.baseball().visibility(),
                    source.baseball().statEntryMode());
        } else if (source.basketball() != null) {
            destination.setRequestId(source.basketball().requestId());
            destination.setSportType(SportType.BASKETBALL);
            destination.setLocalStart(source.basketball().localStart());
            destination.setTimeZone(source.basketball().timeZone());
            destination.setDescription(source.basketball().description());
            destination.setMetadata(new BasketballGameMetadataRequest(
                    source.basketball().metadata().format(),
                    source.basketball().metadata().periods()));
            if (source.basketball().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.basketball().location()));
            }
            applyGameSettings(
                    destination,
                    source.basketball().visibility(),
                    source.basketball().statEntryMode());
        } else if (source.football() != null) {
            destination.setRequestId(source.football().requestId());
            destination.setSportType(SportType.FOOTBALL);
            destination.setLocalStart(source.football().localStart());
            destination.setTimeZone(source.football().timeZone());
            destination.setDescription(source.football().description());
            destination.setMetadata(new FootballGameMetadataRequest(
                    source.football().metadata().format(),
                    source.football().metadata().periods()));
            if (source.football().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.football().location()));
            }
            applyGameSettings(
                    destination,
                    source.football().visibility(),
                    source.football().statEntryMode());
        } else if (source.tennis() != null) {
            destination.setRequestId(source.tennis().requestId());
            destination.setSportType(SportType.TENNIS);
            destination.setLocalStart(source.tennis().localStart());
            destination.setTimeZone(source.tennis().timeZone());
            destination.setDescription(source.tennis().description());
            destination.setMetadata(new TennisGameMetadataRequest(
                    source.tennis().metadata().format(),
                    source.tennis().metadata().bestOf(),
                    source.tennis().metadata().tiebreakFinalSet()));
            if (source.tennis().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.tennis().location()));
            }
            applyGameSettings(
                    destination, source.tennis().visibility(), source.tennis().statEntryMode());
        } else if (source.pickleball() != null) {
            destination.setRequestId(source.pickleball().requestId());
            destination.setSportType(SportType.PICKLEBALL);
            destination.setLocalStart(source.pickleball().localStart());
            destination.setTimeZone(source.pickleball().timeZone());
            destination.setDescription(source.pickleball().description());
            destination.setMetadata(new PickleballGameMetadataRequest(
                    source.pickleball().metadata().format(),
                    source.pickleball().metadata().bestOf(),
                    source.pickleball().metadata().pointsPerGame(),
                    source.pickleball().metadata().winByTwo(),
                    source.pickleball().metadata().scoringType()));
            if (source.pickleball().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.pickleball().location()));
            }
            applyGameSettings(
                    destination,
                    source.pickleball().visibility(),
                    source.pickleball().statEntryMode());
        } else if (source.volleyball() != null) {
            destination.setRequestId(source.volleyball().requestId());
            destination.setSportType(SportType.VOLLEYBALL);
            destination.setLocalStart(source.volleyball().localStart());
            destination.setTimeZone(source.volleyball().timeZone());
            destination.setDescription(source.volleyball().description());
            destination.setMetadata(new VolleyballGameMetadataRequest(
                    source.volleyball().metadata().format(),
                    source.volleyball().metadata().bestOf(),
                    source.volleyball().metadata().pointsPerSet(),
                    source.volleyball().metadata().pointsPerFinalSet(),
                    source.volleyball().metadata().winByTwo()));
            if (source.volleyball().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.volleyball().location()));
            }
            applyGameSettings(
                    destination,
                    source.volleyball().visibility(),
                    source.volleyball().statEntryMode());
        }
        return destination;
    }

    private void applyGameSettings(
            CreateGameRequest destination, GameVisibility visibility, StatEntryMode statEntryMode) {
        if (visibility != null) {
            destination.setVisibility(visibility);
        }
        if (statEntryMode != null) {
            destination.setStatEntryMode(statEntryMode);
        }
    }
}
