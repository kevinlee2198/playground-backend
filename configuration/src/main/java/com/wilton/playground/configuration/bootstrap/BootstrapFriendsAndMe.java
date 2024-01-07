package com.wilton.playground.configuration.bootstrap;

import com.wilton.playground.domain.game.Player;
import com.wilton.playground.game.repository.PlayerRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class BootstrapFriendsAndMe {
    private final PlayerRepository playerRepository;

    @Autowired
    public BootstrapFriendsAndMe(PlayerRepository playerRepository) {
        this.playerRepository = playerRepository;
    }

    public void bootstrapData() {
        Player me = new Player();
        me.setAge(25);
        me.setHeight(180F);
        me.setWeight(80F);
        me.setFirstName("Kevin");
        me.setLastName("Lee");
        me.setCreatedBy("kevlee2198@gmail.com");
        me.setModifiedBy("kevlee2198@gmail.com");

        Player amu = new Player();
        amu.setAge(25);
        amu.setHeight(185F);
        amu.setWeight(60F);
        amu.setFirstName("Amudhan");
        amu.setLastName("Sekar");
        amu.setCreatedBy("amudhan1998@gmail.com");
        amu.setModifiedBy("amudhan1998@gmail.com");

        Player sasank = new Player();
        sasank.setAge(25);
        sasank.setHeight(165F);
        sasank.setWeight(70F);
        sasank.setFirstName("Sasank");
        sasank.setLastName("Sakuri");
        sasank.setCreatedBy("sasank@gmail.com");
        sasank.setModifiedBy("sasank@gmail.com");

        Player stevie = new Player();
        stevie.setAge(25);
        stevie.setHeight(179F);
        stevie.setWeight(70F);
        stevie.setFirstName("Stephen");
        stevie.setLastName("Yang");
        stevie.setCreatedBy("stephen.yang1998@gmail.com");
        stevie.setModifiedBy("stephen.yang1998@gmail.com");

        playerRepository.saveAll(Set.of(me, amu, sasank, stevie));
    }
}
