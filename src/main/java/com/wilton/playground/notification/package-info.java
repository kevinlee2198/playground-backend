@ApplicationModule(
        allowedDependencies = {
            "common",
            "user :: domain",
            "user :: service",
            "user :: repository",
            "user :: dto",
            "user :: exception",
            "user :: dto.error",
            "user :: service.dto.event",
            "core :: domain",
            "core :: service",
            "core :: dto",
            "core :: controller.dto",
            "core :: factory",
            "core :: service.dto.event",
            "resource :: domain",
            "resource :: dto",
            "resource :: dto.error",
            "resource :: service"
        })
package com.wilton.playground.notification;

import org.springframework.modulith.ApplicationModule;
