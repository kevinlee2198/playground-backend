package com.wilton.playground.api.game.controller;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.service.GameApiService;
import com.wilton.playground.api.game.service.GameEventApiService;
import com.wilton.playground.api.search.ApiFilter;
import com.wilton.playground.common.game.SportType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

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

    @PostMapping("/search/summary")
    public Page<GameDto.Response.Summary> searchGameSummaries(@Validated @RequestBody List<ApiFilter> filters, Pageable pageable) {
        return gameApiService.searchGames(filters, pageable);
    }

    @PostMapping
    public GameDto.Response.Full createNewGame(@Validated @RequestBody GameDto.Request.Save saveGameRequest) {
        return gameApiService.createNewGame(saveGameRequest);
    }

    @PutMapping("/{id}")
    public GameDto.Response.Full saveGame(@PathVariable Long id, @Validated @RequestBody GameDto.Request.Save saveGameRequest) {
        return gameApiService.saveGame(id, saveGameRequest);
    }

    @DeleteMapping("/{id}")
    public void deleteGame(@PathVariable Long id) {
        gameApiService.deleteGame(id);
    }

    @PutMapping("/{id}/start")
    public boolean startGame(@PathVariable Long id) {
        return gameEventApiService.startGame(id);
    }

    @PutMapping("/{id}/finish")
    public boolean finishGame(@PathVariable Long id) {
        return gameEventApiService.finishGame(id);
    }

    @GetMapping("/sport-types")
    public SportType[] getSportTypes() {
        return SportType.values();
    }
}
