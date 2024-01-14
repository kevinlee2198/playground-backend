package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.statistic.service.dto.GameScore;
import org.springframework.data.domain.Page;

import java.util.Collection;

public interface GameApiConversionService {
    /**
     * Converts an API request to an internal request
     * @param saveRequest api request
     * @return internal request
     */
    GameSaveRequest convert(GameDto.Request.Save saveRequest);

    /**
     * Converts game information to the full api response
     * @param game the game
     * @param score the score of the game
     * @param livestreams livestreams of the game
     * @return the game api response
     */
    GameDto.Response.Full convert(Game game, GameScore score, Collection<Livestream> livestreams);

    /**
     * Converts game information to the full api response
     * @param games page of games
     * @param scores scores of the games
     * @param livestreams livestreams of the games
     * @return a page of the game api response
     */
    Page<GameDto.Response.Full> convert(Page<Game> games, Collection<GameScore> scores, Collection<Livestream> livestreams);
}
