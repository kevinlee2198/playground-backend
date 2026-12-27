package com.wilton.playground.user.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.dto.UpdateAthleticProfileRequest;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Window;
import org.springframework.security.oauth2.jwt.Jwt;

public interface PlaygroundUserService {
    Optional<PlaygroundUser> getUser(Long id, PlaygroundPrincipal principal);

    Optional<PlaygroundUser> getByKeycloakSub(String keycloakSub);

    Optional<PlaygroundUser> getUserByUsername(String username, PlaygroundPrincipal principal);

    PlaygroundUser getUserStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    PlaygroundUser getUserByUsernameStrict(String username, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    Window<PlaygroundUser> getUsers(Collection<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<PlaygroundUser> searchUsers(
            String query, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    /**
     * Creates the account of the token's person, or answers the one another request created in the meantime. Takes a
     * lock, so look with {@link #getByKeycloakSub} first. Another account that holds the token's username loses it, as
     * in {@link #syncWithToken}.
     */
    PlaygroundUser createUserIfMissing(Jwt jwt);

    /**
     * Stores the username, verified email, first name and last name of the token where they differ from {@code user},
     * and answers the user as it is stored. Never throws when the database refuses the change: the user then keeps the
     * old values, and the next call tries again. A token issued before the user's last change stores nothing, so an
     * older one still in use cannot bring old values back. Another account that holds the token's username, and has not
     * changed since the token was issued, gets a placeholder that nobody can register, until its own person returns.
     */
    PlaygroundUser syncWithToken(PlaygroundUser user, Jwt jwt);

    PlaygroundUser updateUser(UpdateUserRequest request, PlaygroundPrincipal principal);

    PlaygroundUser updateAthleticProfile(UpdateAthleticProfileRequest request, PlaygroundPrincipal principal);
}
