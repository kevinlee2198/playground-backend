@ApplicationModule(
        displayName = "League",
        allowedDependencies = {"common", "user :: domain", "notification :: domain", "notification :: service"})
package com.wilton.playground.league;

import org.springframework.modulith.ApplicationModule;
