package com.wilton.playground.api.game.controller;

import com.wilton.playground.api.game.controller.dto.LivestreamDto;
import com.wilton.playground.api.game.service.LivestreamApiService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/livestream")
public class LivestreamController {
    private final LivestreamApiService livestreamApiService;

    @Autowired
    public LivestreamController(LivestreamApiService livestreamApiService) {
        this.livestreamApiService = livestreamApiService;
    }

    @GetMapping
    public LivestreamDto.Response.Full getLivestream(@RequestParam(name = "game_id") Long gameId,
                                                     @RequestParam(name = "streamer") String streamer) {
        return livestreamApiService.getLivestream(gameId, streamer);
    }

    @PutMapping
    public LivestreamDto.Response.Full saveLivestream(@AuthenticationPrincipal Jwt jwt,
                                                      @Validated @RequestBody LivestreamDto.Request.Save saveLivestreamRequest) {
        return livestreamApiService.saveLivestream(jwt.getClaimAsString("email"), saveLivestreamRequest);
    }

    public LivestreamDto.Response.Full endLivestream(@AuthenticationPrincipal Jwt jwt,
                                                     @RequestParam(name = "game_id") Long gameId) {
        return livestreamApiService.endLivestream(gameId, jwt.getClaimAsString("email"));
    }
}
