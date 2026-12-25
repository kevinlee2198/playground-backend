package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.GameInvitation;
import java.util.List;

public record SentGameInvitations(List<GameInvitation> invitations, List<Long> notInvited) {}
