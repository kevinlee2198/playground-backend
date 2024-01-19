package com.wilton.playground.domain;

import com.wilton.playground.domain.game.Player;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class EntityUtilTest {

    @Test
    public void testConvertEntitiesToMapById() {
        Player player1 = new Player();
        player1.setId(1L);
        player1.setFirstName("Player1");

        Player player2 = new Player();
        player2.setId(2L);
        player2.setFirstName("Player2");

        Map<Long, Player> expected = Map.of(player1.getId(), player1, player2.getId(), player2);

        Map<Long, Player> result = EntityUtil.convertEntitiesToMapById(Set.of(player1, player2));
        assertEquals(expected, result);
    }
}
