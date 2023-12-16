package com.wilton.playground.api.game.controller;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.service.GameApiService;
import com.wilton.playground.api.game.service.GameEventApiService;
import com.wilton.playground.common.game.SportType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/game")
public class GameController {
    private final GameApiService gameApiService;
    private final GameEventApiService gameEventApiService;

    @Autowired
    public GameController(GameApiService gameApiService, GameEventApiService gameEventApiService) {
        this.gameApiService = gameApiService;
        this.gameEventApiService = gameEventApiService;
    }

    @GetMapping("/{id}")
    public GameDto.Response.Full getGame(@PathVariable Long id) {
        return gameApiService.getGame(id);
    }

    @PostMapping
    public GameDto.Response.Full createNewGame(@AuthenticationPrincipal Jwt principal,
                                               @Validated @RequestBody GameDto.Request.Save saveGameRequest) {
        return gameApiService.createNewGame(principal, saveGameRequest);
    }

    @PutMapping("/{id}")
    public GameDto.Response.Full saveGame(@AuthenticationPrincipal Jwt principal,
                                          @PathVariable Long id, @Validated @RequestBody GameDto.Request.Save saveGameRequest) {
        return gameApiService.saveGame(principal, id, saveGameRequest);
    }

    @DeleteMapping("/{id}")
    public void deleteGame(@AuthenticationPrincipal Jwt principal,
                           @PathVariable Long id) {
        gameApiService.deleteGame(principal, id);
    }

    @PutMapping("/{id}/start")
    public boolean startGame(@AuthenticationPrincipal Jwt principal,
                             @PathVariable Long id) {
        return gameEventApiService.startGame(principal, id);
    }

    @PutMapping("/{id}/finish")
    public boolean finishGame(@AuthenticationPrincipal Jwt principal,
                              @PathVariable Long id) {
        return gameEventApiService.finishGame(principal, id);
    }

    @GetMapping("/sport-types")
    public SportType[] getSportTypes() {
        return SportType.values();
    }
}
