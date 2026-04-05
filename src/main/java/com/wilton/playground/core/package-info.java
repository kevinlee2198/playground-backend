@ApplicationModule(
        allowedDependencies = {
            "common",
            "user :: domain",
            "user :: service",
            "user :: repository",
            "user :: dto",
            "user :: exception",
            "user :: service.dto.event",
            "resource :: domain",
            "resource :: service",
            "resource :: dto.error"
        })
package com.wilton.playground.core;

import org.springframework.modulith.ApplicationModule;
