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
            "notification :: service.dto",
            "notification :: dto",
            "core :: controller.dto",
            "core :: controller.dto.error",
            "core :: factory",
            "core :: domain",
            "core :: domain.sport",
            "core :: domain.score",
            "core :: dto",
            "core :: dto.sport",
            "core :: repository",
            "core :: security",
            "core :: service",
            "core :: service.dto.event",
            "resource :: domain",
            "resource :: service",
            "resource :: dto"
        })
package com.wilton.playground.league;

import org.springframework.modulith.ApplicationModule;
