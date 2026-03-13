package com.wilton.playground.user.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Window;
import org.springframework.security.oauth2.jwt.Jwt;

public interface PlaygroundUserService {
    /**
     *
     * @param id id of the user
     * @param principal the user making the request
     * @return the user if present
     */
    Optional<PlaygroundUser> getUser(String id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    Optional<PlaygroundUser> getUserByUsername(String username, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    /**
     *
     * @param id id of the user
     * @param principal the user making the request
     * @return the user
     * @throws ResourceNotFoundException if the user cannot be found
     */
    PlaygroundUser getUserStrict(String id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    PlaygroundUser getUserByUsernameStrict(String username, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    /**
     *
     * @param ids user ids
     * @param principal the user making the request
     * @return users
     */
    Window<PlaygroundUser> getUsers(Collection<String> ids, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     *
     * @param playerIds player IDs
     * @param principal the user making the request
     * @return users
     */
    Window<PlaygroundUser> getUsersFromPlayerIds(
            Collection<Long> playerIds, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * Search for users with a similar name / email to the query string
     * @param query
     * @param scrollable
     * @param principal
     * @param blockedUserContext the blocked-user context for the current request
     * @return
     */
    Window<PlaygroundUser> searchUsers(
            String query, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);

    /**
     *
     * @param jwt the JWT token to create a user from
     * @return the created user
     */
    PlaygroundUser createUser(Jwt jwt);

    /**
     * Update the current user's profile fields.
     *
     * @param request the update request
     * @param principal the authenticated user
     * @return the updated user
     */
    PlaygroundUser updateUser(UpdateUserRequest request, PlaygroundPrincipal principal);
}
