@ApplicationModule(
        displayName = "League",
        allowedDependencies = {
            "common",
            "user :: domain",
            "user :: repository",
            "user :: service",
            "user :: dto",
            "notification :: domain",
            "notification :: service",
            "notification :: dto",
            "core :: controller.dto",
            "core :: controller.dto.error",
            "core :: domain",
            "core :: dto",
            "core :: repository",
            "core :: service"
        })
package com.wilton.playground.league;

import org.springframework.modulith.ApplicationModule;
