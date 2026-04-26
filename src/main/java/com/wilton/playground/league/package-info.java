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
            "core :: domain",
            "core :: repository",
            "core :: service",
            "core :: service.dto"
        })
package com.wilton.playground.league;

import org.springframework.modulith.ApplicationModule;
