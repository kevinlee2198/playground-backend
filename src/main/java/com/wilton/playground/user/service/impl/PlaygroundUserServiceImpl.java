package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Collection;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlaygroundUserServiceImpl implements PlaygroundUserService {
    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    public PlaygroundUserServiceImpl(PlaygroundUserRepository playgroundUserRepository) {
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PlaygroundUser> getUser(String id) {
        return playgroundUserRepository.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public PlaygroundUser getUserStrict(String id) {
        return getUser(id).orElseThrow(() -> new ResourceNotFoundException("user", "id", id));
    }

    @Override
    public Window<PlaygroundUser> getUsers(Collection<String> ids, Scrollable scrollable) {
        return playgroundUserRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public PlaygroundUser createUser(Jwt jwt) {
        PlaygroundUser playgroundUser = new PlaygroundUser();
        playgroundUser.setId(jwt.getSubject());
        playgroundUser.setEmail(SecurityUtil.getPrincipalEmail(jwt));
        playgroundUser.setFirstName(SecurityUtil.getPrincipalFirstName(jwt));
        playgroundUser.setLastName(SecurityUtil.getPrincipalLastName(jwt));
        playgroundUser.setDisplayName(playgroundUser.getEmail());

        return playgroundUserRepository.save(playgroundUser);
    }
}
