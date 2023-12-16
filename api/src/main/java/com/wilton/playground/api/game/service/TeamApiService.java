package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;

public interface TeamApiService {

    /**
     * Get team from ID
     *
     * @param id team ID
     * @return team model of specified team
     * @throws ResourceNotFoundException if cannot find team with the specified id
     */
    TeamDto.Response.Full getTeam(Long id);

    /**
     * Creates a new team
     *
     * @param principal       the user creating the team
     * @param saveTeamRequest team to be saved
     * @return saved team
     */
    TeamDto.Response.Full createNewTeam(Jwt principal, TeamDto.Request.Save saveTeamRequest);

    /**
     * Saves a team
     * Creates a new team if it does not exist, otherwise updates it
     *
     * @param principal       the user saving the team
     * @param id              team id to update
     * @param saveTeamRequest team to be saved
     * @return saved team
     */
    TeamDto.Response.Full saveTeam(Jwt principal, Long id, TeamDto.Request.Save saveTeamRequest);

    /**
     * Deletes a team
     *
     * @param principal the user deleting the team
     * @param id        team ID
     */
    void deleteTeam(Jwt principal, Long id);
}
