@ApplicationModule(
        allowedDependencies = {
            "common",
            "user :: service",
            "core :: service",
            "notification :: domain",
            "notification :: service",
            "notification :: service.dto",
            "resource :: domain",
            "resource :: service"
        })
package com.wilton.playground.report;

import org.springframework.modulith.ApplicationModule;
