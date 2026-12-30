@ApplicationModule(
        allowedDependencies = {
            "common",
            "user :: service",
            "core :: service",
            "notification :: service",
            "resource :: domain",
            "resource :: service"
        })
package com.wilton.playground.report;

import org.springframework.modulith.ApplicationModule;
