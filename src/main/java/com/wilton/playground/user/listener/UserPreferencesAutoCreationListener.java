package com.wilton.playground.user.listener;

import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.event.UserCreatedApplicationEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class UserPreferencesAutoCreationListener {
    private static final Logger log = LoggerFactory.getLogger(UserPreferencesAutoCreationListener.class);

    private final UserPreferencesRepository userPreferencesRepository;
    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    public UserPreferencesAutoCreationListener(
            UserPreferencesRepository userPreferencesRepository, PlaygroundUserRepository playgroundUserRepository) {
        this.userPreferencesRepository = userPreferencesRepository;
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @EventListener
    public void onUserCreated(UserCreatedApplicationEvent event) {
        log.info("Creating user preferences for new user: {}", event.userId());
        UserPreferences preferences = new UserPreferences();
        preferences.setPlaygroundUser(playgroundUserRepository.getReferenceById(event.userId()));
        userPreferencesRepository.save(preferences);
    }
}
