package com.wilton.playground.core.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.dto.event.UserCreatedApplicationEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PlayerAutoCreationListenerTest {

    @Mock
    private PlayerRepository playerRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @InjectMocks
    private PlayerAutoCreationListener listener;

    @Test
    void onUserCreated_createsPlayerForUser() {
        PlaygroundUser userRef = new PlaygroundUser();
        userRef.setId("user-1");
        when(playgroundUserRepository.getReferenceById("user-1")).thenReturn(userRef);
        when(playerRepository.save(any(Player.class))).thenAnswer(inv -> inv.getArgument(0));

        listener.onUserCreated(new UserCreatedApplicationEvent("user-1"));

        ArgumentCaptor<Player> captor = ArgumentCaptor.forClass(Player.class);
        verify(playerRepository).save(captor.capture());
        assertThat(captor.getValue().getPlaygroundUser()).isEqualTo(userRef);
    }
}
