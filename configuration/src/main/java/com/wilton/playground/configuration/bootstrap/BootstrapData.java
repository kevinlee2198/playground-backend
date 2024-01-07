package com.wilton.playground.configuration.bootstrap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(value = 2)
public class BootstrapData implements CommandLineRunner {
    private final BootstrapFriendsAndMe bootstrapFriendsAndMe;

    @Autowired
    public BootstrapData(BootstrapFriendsAndMe bootstrapFriendsAndMe) {
        this.bootstrapFriendsAndMe = bootstrapFriendsAndMe;
    }

    @Override
    public void run(String... args) {
        bootstrapFriendsAndMe.bootstrapData();
    }
}
