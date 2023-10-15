package com.wilton.playground.api.game.controller;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.api.game.service.TeamApiService;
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
    @PreAuthorize("hasAnyRole('ADMIN', 'USER')")
    public TeamDto.Response.Full createNewTeam(@Validated @RequestBody TeamDto.Request.Save saveTeamRequest) {
        return teamApiService.createNewTeam(saveTeamRequest);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'USER')")
    public TeamDto.Response.Full saveTeam(@PathVariable Long id, @Validated @RequestBody TeamDto.Request.Save saveTeamRequest) {
        return teamApiService.saveTeam(id, saveTeamRequest);
    }

    @DeleteMapping("/{id}")
    public void deleteTeam(@PathVariable Long id) {
        teamApiService.deleteTeam(id);
    }
}
