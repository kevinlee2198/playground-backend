package com.wilton.playground.user.service;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.modulith.NamedInterface;
import org.springframework.security.oauth2.jwt.Jwt;

@NamedInterface
public interface PlaygroundUserService {
    /**
     *
     * @param id id of the user
     * @return the user if present
     */
    Optional<PlaygroundUser> getUser(String id);

    /**
     *
     * @param id id of the user
     * @return the user
     * @throws ResourceNotFoundException if the user cannot be found
     */
    PlaygroundUser getUserStrict(String id) throws ResourceNotFoundException;

    /**
     *
     * @param ids user ids
     * @return users
     */
    List<PlaygroundUser> getUsers(Collection<String> ids);

    /**
     *
     * @param jwt the JWT token to create a user from
     * @return the created user
     */
    PlaygroundUser createUser(Jwt jwt);
}
