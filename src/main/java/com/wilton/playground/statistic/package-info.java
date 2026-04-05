@ApplicationModule(
        allowedDependencies = {
            "common",
            "user :: domain",
            "core :: domain",
            "core :: service",
            "core :: dto",
            "core :: controller.dto",
            "core :: controller.dto.event",
            "core :: factory",
            "core :: repository",
            "core :: security",
            "core :: service.dto.event"
        })
package com.wilton.playground.statistic;

import org.springframework.modulith.ApplicationModule;
