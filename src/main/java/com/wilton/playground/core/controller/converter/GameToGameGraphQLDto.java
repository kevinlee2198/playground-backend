package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameRecordingGraphQLDto;
import com.wilton.playground.core.domain.Game;
import org.springframework.core.convert.converter.Converter;

public class GameToGameGraphQLDto implements Converter<Game, GameGraphQLDto> {
    @Override
    public GameGraphQLDto convert(Game source) {
        GameGraphQLDto destination = new GameGraphQLDto();
        destination.setId(source.getId());
        destination.setDescription(source.getDescription());
        destination.setGameStatus(source.getGameStatus());
        destination.setSportType(source.getSportType());
        destination.setStartDate(source.getStartDate());
        destination.setEndDate(source.getEndDate());
        destination.setVisibility(source.getVisibility());
        destination.setStatEntryMode(source.getStatEntryMode());

        if (source.getLocation() != null) {
            destination.setLocationId(source.getLocation().getId());
        }

        destination.setLeagueId(source.getLeagueId());
        destination.setSeasonId(source.getSeasonId());
        destination.setGroupId(source.getGroupId());
        destination.setSourceSeriesId(source.getSourceSeriesId());
        destination.setSourceOccurrenceDate(source.getSourceOccurrenceDate());
        destination.setOrigin(source.getOrigin());
        destination.setStartDay(source.getStartDay());
        destination.setScoreRecorded(source.isScoreRecorded());
        destination.setRevision(source.getRevision());
        if (source.isRecorded()) {
            destination.setRecording(new GameRecordingGraphQLDto(
                    source.getId(), source.getResultRecordedById(), source.getResultRecordedAt()));
        }

        return destination;
    }
}
