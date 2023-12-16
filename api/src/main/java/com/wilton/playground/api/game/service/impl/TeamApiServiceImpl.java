package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.api.game.service.TeamApiService;
import com.wilton.playground.common.exception.PlaygroundConversionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.service.TeamService;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

@Service
public class TeamApiServiceImpl implements TeamApiService {
    private final TeamService teamService;
    private final ConversionService conversionService;

    @Autowired
    public TeamApiServiceImpl(TeamService teamService, ConversionService conversionService) {
        this.teamService = teamService;
        this.conversionService = conversionService;
    }

    @Override
    public TeamDto.Response.Full getTeam(Long id) {
        return teamService.getTeam(id)
                .map(team -> conversionService.convert(team, TeamDto.Response.Full.class))
                .orElseThrow(() -> new ResourceNotFoundException("team", "id", id));
    }

    @Override
    public TeamDto.Response.Full createNewTeam(Jwt principal, TeamDto.Request.Save saveTeamRequest) {
        return saveTeam(principal, null, saveTeamRequest);
    }

    @Override
    public TeamDto.Response.Full saveTeam(Jwt principal, Long id, TeamDto.Request.Save saveTeamRequest) {
        TeamSaveRequest requestInternal = conversionService.convert(saveTeamRequest, TeamSaveRequest.class);
        if (requestInternal == null) {
            throw new PlaygroundConversionException("Unable to convert saveTeamRequest to TeamSaveRequest");
        }
        requestInternal.setId(id);
        return conversionService.convert(teamService.saveTeam(principal, requestInternal), TeamDto.Response.Full.class);
    }

    @Override
    public void deleteTeam(Jwt principal, Long id) {
        teamService.deleteTeam(principal, id);
    }
}
