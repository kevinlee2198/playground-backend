package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.SaveLivestreamInput;
import com.wilton.playground.api.graphql.game.dto.SaveLivestreamResponse;
import org.springframework.security.oauth2.jwt.Jwt;

public interface LivestreamMutation {
    /**
     * Save a livestream to a running game
     * @param principal the user doing the streaming
     * @param input the livestream information to save
     * @return the saved livestream
     */
    SaveLivestreamResponse saveLivestream(Jwt principal, SaveLivestreamInput input);
}
