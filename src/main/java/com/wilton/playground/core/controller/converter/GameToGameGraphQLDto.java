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
        destination.setCancelNote(source.getCancelNote());
        destination.setSportType(source.getSportType());
        destination.setStartDate(source.getStartDate());
        destination.setEndDate(source.getEndDate());
        destination.setStartedAt(source.getStartedAt());
        destination.setEndedAt(source.getEndedAt());
        destination.setTimeZone(source.getTimeZone());
        destination.setVisibility(source.getAudience());
        destination.setShareToken(source.getShareToken());
        destination.setStatEntryMode(source.getStatEntryMode());
        destination.setPlaces(source.getPlaces());

        destination.setLeagueId(source.getLeagueId());
        destination.setSeasonId(source.getSeasonId());
        destination.setKind(source.getKind());
        destination.setGroupId(source.getGroupId());
        destination.setSourceSeriesId(source.getSourceSeriesId());
        destination.setOrigin(source.getOrigin());
        destination.setStartDay(source.getStartDay());
        destination.setRevision(source.getRevision());
        if (source.isRecorded()) {
            Long shownRecorderId = destination.isLoggedInASeason() ? null : source.getResultRecordedById();
            destination.setRecording(
                    new GameRecordingGraphQLDto(source.getId(), shownRecorderId, source.getResultRecordedAt()));
        }

        return destination;
    }
}
