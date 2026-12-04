package com.wilton.playground.league.shared.controller.dto.error;

import com.wilton.playground.league.shared.domain.OwnerType;

public record InvitationOwnerArchivedError(String message, OwnerType ownerType) {

    public static InvitationOwnerArchivedError forOwner(OwnerType ownerType) {
        String message =
                switch (ownerType) {
                    case LEAGUE -> "This league is archived and isn't accepting new members.";
                    case GROUP -> "This group is archived and isn't accepting new members.";
                };
        return new InvitationOwnerArchivedError(message, ownerType);
    }
}
