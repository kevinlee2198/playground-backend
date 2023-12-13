package com.wilton.playground.api.game.controller;

import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.api.game.service.PlayerApiService;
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
@RequestMapping("/api/player")
public class PlayerController {
    private final PlayerApiService playerApiService;

    @Autowired
    public PlayerController(PlayerApiService playerApiService) {
        this.playerApiService = playerApiService;
    }

    @GetMapping
    public PlayerDto.Response.Full getPlayer(@AuthenticationPrincipal Jwt jwt) {
        return playerApiService.getPlayer(jwt);
    }

    @GetMapping("/{id}")
    public PlayerDto.Response.Full getPlayer(@PathVariable Long id) {
        return playerApiService.getPlayer(id);
    }

    @PostMapping
    public PlayerDto.Response.Full createNewPlayer(@AuthenticationPrincipal Jwt principal,
                                                   @Validated @RequestBody PlayerDto.Request.Save savePlayerRequest) {
        return playerApiService.createNewPlayer(principal, savePlayerRequest);
    }

    @PutMapping("/{id}")
    public PlayerDto.Response.Full savePlayer(@AuthenticationPrincipal Jwt principal,
                                              @PathVariable Long id, @Validated @RequestBody PlayerDto.Request.Save savePlayerRequest) {
        return playerApiService.savePlayer(principal, id, savePlayerRequest);
    }

    @DeleteMapping("/{id}")
    public void deletePlayer(@AuthenticationPrincipal Jwt principal,
                             @PathVariable Long id) {
        playerApiService.deletePlayer(principal, id);
    }
}
