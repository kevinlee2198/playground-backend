package com.wilton.playground.league.shared.controller.dto.error;

import com.wilton.playground.league.shared.domain.OwnerType;

/**
 * The answer to an invitation's recipient or a link holder when the owning League or Group is archived (A2a D2,
 * D6). Fixed copy and the owner type only: the caller may not be able to read the owner, so no id or name.
 */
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
