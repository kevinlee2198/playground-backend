package com.wilton.playground.api.game.controller;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.service.GameApiService;
import com.wilton.playground.common.game.SportType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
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

    @Autowired
    public GameController(GameApiService gameApiService) {
        this.gameApiService = gameApiService;
    }

    @GetMapping("/{id}")
    public GameDto.Response.Full getGame(@PathVariable Long id) {
        return gameApiService.getGame(id);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'USER')")
    public GameDto.Response.Full createNewGame(@Validated @RequestBody GameDto.Request.Save saveGameRequest) {
        return gameApiService.createNewGame(saveGameRequest);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'USER')")
    public GameDto.Response.Full saveGame(@PathVariable Long id, @Validated @RequestBody GameDto.Request.Save saveGameRequest) {
        return gameApiService.saveGame(id, saveGameRequest);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'USER')")
    public void deleteGame(@PathVariable Long id) {
        gameApiService.deleteGame(id);
    }

    @GetMapping("/sport-types")
    public SportType[] getSportTypes() {
        return SportType.values();
    }
}
