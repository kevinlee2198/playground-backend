package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.Invitation;
import java.util.List;

public record SendInvitationsResult(List<Invitation> invitations, List<String> skippedDuplicateKeys) {}
