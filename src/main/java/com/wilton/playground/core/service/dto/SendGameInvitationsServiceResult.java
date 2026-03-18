package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.GameInvitation;
import java.util.List;

public record SendGameInvitationsServiceResult(List<SendGameInvitationItemServiceResult> results) {

    public record SendGameInvitationItemServiceResult(String userId, GameInvitation invitation, Exception error) {}
}
