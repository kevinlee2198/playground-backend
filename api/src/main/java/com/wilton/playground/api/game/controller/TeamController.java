package com.wilton.playground.api.game.controller;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.api.game.service.TeamApiService;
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
@RequestMapping("/api/team")
public class TeamController {
    private final TeamApiService teamApiService;

    @Autowired
    public TeamController(TeamApiService teamApiService) {
        this.teamApiService = teamApiService;
    }

    @GetMapping("/{id}")
    public TeamDto.Response.Full getTeam(@PathVariable Long id) {
        return teamApiService.getTeam(id);
    }

    @PostMapping
    public TeamDto.Response.Full createNewTeam(@AuthenticationPrincipal Jwt principal,
                                               @Validated @RequestBody TeamDto.Request.Save saveTeamRequest) {
        return teamApiService.createNewTeam(principal, saveTeamRequest);
    }

    @PutMapping("/{id}")
    public TeamDto.Response.Full saveTeam(@AuthenticationPrincipal Jwt principal,
                                          @PathVariable Long id, @Validated @RequestBody TeamDto.Request.Save saveTeamRequest) {
        return teamApiService.saveTeam(principal, id, saveTeamRequest);
    }

    @DeleteMapping("/{id}")
    public void deleteTeam(@AuthenticationPrincipal Jwt principal,
                           @PathVariable Long id) {
        teamApiService.deleteTeam(principal, id);
    }
}
