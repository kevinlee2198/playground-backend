package com.wilton.playground.core.listener;

import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.dto.event.UserCreatedApplicationEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class PlayerAutoCreationListener {
    private static final Logger log = LoggerFactory.getLogger(PlayerAutoCreationListener.class);

    private final PlayerRepository playerRepository;
    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    public PlayerAutoCreationListener(
            PlayerRepository playerRepository, PlaygroundUserRepository playgroundUserRepository) {
        this.playerRepository = playerRepository;
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @EventListener
    public void onUserCreated(UserCreatedApplicationEvent event) {
        log.info("Creating player for new user: {}", event.userId());
        Player player = new Player();
        player.setPlaygroundUser(playgroundUserRepository.getReferenceById(event.userId()));
        playerRepository.save(player);
    }
}
