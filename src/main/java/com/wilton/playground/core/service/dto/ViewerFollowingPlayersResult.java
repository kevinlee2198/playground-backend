package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.Player;
import java.util.List;

/**
 * Wrapper holding the capped list of following players for a game
 * and the true total count (for "and N others" display).
 */
public record ViewerFollowingPlayersResult(List<Player> players, int totalCount) {}
