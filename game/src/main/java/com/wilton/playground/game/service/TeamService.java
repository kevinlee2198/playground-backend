package com.wilton.playground.game.service;

import com.wilton.playground.game.domain.Team;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

public interface TeamService {
    /**
     * Get team from ID
     *
     * @param id team ID
     * @return specified team
     */
    Optional<Team> getTeam(Long id);

    /**
     * Saves changes to a team
     * Creates a new team if it does not exist, otherwise updates it
     *
     * @param principal       the user saving the team
     * @param teamSaveRequest team to be saved
     * @return saved team
     */
    Team saveTeam(Jwt principal, TeamSaveRequest teamSaveRequest);

    /**
     * Deletes a team
     *
     * @param principal the user deleting the team
     * @param id        team ID
     */
    void deleteTeam(Jwt principal, Long id);
}
