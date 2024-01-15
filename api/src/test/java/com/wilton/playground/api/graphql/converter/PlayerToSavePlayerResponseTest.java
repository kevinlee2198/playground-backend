package com.wilton.playground.api.graphql.converter;

import com.wilton.playground.api.graphql.game.converter.PlayerToSavePlayerResponse;
import com.wilton.playground.api.graphql.game.dto.SavePlayerResponse;
import com.wilton.playground.domain.game.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class PlayerToSavePlayerResponseTest {
    private PlayerToSavePlayerResponse converter;

    @BeforeEach
    public void setUp() {
        converter = new PlayerToSavePlayerResponse();
    }

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new Player()));
    }

    @Test
    public void testConvert() {
        Player player = new Player();
        player.setId(1L);
        player.setFirstName("Kevin");
        player.setLastName("Lee");
        player.setAge(23);
        player.setHeight(180F);
        player.setWeight(80F);

        SavePlayerResponse response = converter.convert(player);

        assertNotNull(response);
        assertEquals(player.getId(), response.id());
        assertEquals(player.getFirstName(), response.firstName());
        assertEquals(player.getLastName(), response.lastName());
        assertEquals(player.getAge(), response.age());
        assertEquals(player.getHeight(), response.height());
        assertEquals(player.getWeight(), response.weight());
    }
}
