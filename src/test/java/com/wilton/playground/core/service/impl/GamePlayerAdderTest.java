package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GamePlayer;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GamePlayerRepository;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GamePlayerAdderTest {

    private static final Long GAME_ID = 1L;
    private static final Long ACCOUNT_ID = 7L;

    @Mock
    private GamePlayerRepository gamePlayerRepository;

    @Mock
    private PersonService personService;

    private final GameSide side = new GameSide();
    private final Person account = person(70L, ACCOUNT_ID);
    private final Person guest = person(71L, null);
    private GamePlayerAdder gamePlayerAdder;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gamePlayerAdder = new GamePlayerAdder(gamePlayerRepository, personService);
        Game game = new Game();
        game.setId(GAME_ID);
        side.setGame(game);
    }

    @Test
    void givesEachPersonAPlaceOnTheSide_inTheGameOfTheSide() {
        List<Person> playing = List.of(person(72L, null));
        when(gamePlayerRepository.findPersonsByGameId(GAME_ID)).thenReturn(playing);

        gamePlayerAdder.add(side, List.of(account, guest));

        ArgumentCaptor<List<GamePlayer>> saved = ArgumentCaptor.captor();
        verify(gamePlayerRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(GamePlayer::getPerson).containsExactly(account, guest);
        assertThat(saved.getValue()).allSatisfy(player -> {
            assertThat(player.getSide()).isSameAs(side);
            assertThat(player.getGame()).isSameAs(side.getGame());
        });
    }

    @Test
    void anAccountIsPlacedAsItsOwnPerson() {
        when(personService.getOwnPersons(Set.of(ACCOUNT_ID))).thenReturn(List.of(account));

        gamePlayerAdder.addAccounts(side, Set.of(ACCOUNT_ID));

        ArgumentCaptor<List<GamePlayer>> saved = ArgumentCaptor.captor();
        verify(gamePlayerRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(GamePlayer::getPerson).containsExactly(account);
    }

    @Test
    void aPersonWhoPlaysInTheGame_isRefused() {
        when(gamePlayerRepository.findPersonsByGameId(GAME_ID)).thenReturn(List.of(guest));

        assertDuplicate(List.of(person(71L, null)));
    }

    @Test
    void anAccountThatPlaysInTheGameAsAnotherPerson_isRefused() {
        List<Person> playing = List.of(person(72L, ACCOUNT_ID));
        when(gamePlayerRepository.findPersonsByGameId(GAME_ID)).thenReturn(playing);

        assertDuplicate(List.of(account));
    }

    @Test
    void onePersonTwice_orOneAccountAsTwoPersons_areRefused() {
        assertDuplicate(List.of(guest, guest));
        assertDuplicate(List.of(account, person(72L, ACCOUNT_ID)));
    }

    @Test
    void nobodyToPlace_readsAndWritesNothing() {
        gamePlayerAdder.add(side, List.of());

        verifyNoInteractions(gamePlayerRepository);
    }

    private void assertDuplicate(List<Person> persons) {
        assertThatThrownBy(() -> gamePlayerAdder.add(side, persons)).isInstanceOf(DuplicateException.class);
        verify(gamePlayerRepository, never()).saveAll(any());
    }

    private static Person person(Long id, Long userId) {
        Person person = mock(Person.class);
        when(person.getId()).thenReturn(id);
        when(person.getUserId()).thenReturn(userId);
        return person;
    }
}
