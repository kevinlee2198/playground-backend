package com.wilton.playground.configuration.graphql.service.impl;

import com.netflix.graphql.dgs.DgsQueryExecutor;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.game.service.PlayerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.util.LinkedHashMap;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

@SpringBootTest
public class PlayerDataFetcherImplTest {
    @Autowired
    private DgsQueryExecutor dgsQueryExecutor;
    @MockBean
    private PlayerService playerService;

    @Test
    public void testPlayer() {
        Player expected = new Player();
        expected.setId(1L);
        expected.setFirstName("Jayson");
        expected.setLastName("Tatum");
        expected.setAge(26);
        expected.setHeight(80F);
        expected.setWeight(100F);

        when(playerService.getPlayer(anyLong())).thenReturn(Optional.of(expected));

        LinkedHashMap<String, Object> result = dgsQueryExecutor.executeAndExtractJsonPath(
                " { player(id: 1) { " +
                            "id " +
                            "firstName " +
                            "lastName " +
                            "age " +
                            "}" +
                        "}",
                "data.player");

        assertNotNull(result);
        assertEquals(expected.getId(), Long.parseLong((String) result.get("id")));
        assertEquals(expected.getFirstName(), result.get("firstName"));
        assertEquals(expected.getLastName(), result.get("lastName"));
        assertEquals(expected.getAge(), result.get("age"));
    }
}
