plugins {
    id("spring-conventions")
    id("playground-config")
    alias(libs.plugins.nohttp)
    alias(libs.plugins.gradle.modernizer)
}

dependencies {
    implementation(project(mapOf("path" to ":api")))
    implementation(project(mapOf("path" to ":common")))
    implementation(project(mapOf("path" to ":game")))
    implementation(project(mapOf("path" to ":statistic")))

    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-cache")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-web")
    developmentOnly("org.springframework.boot:spring-boot-devtools")
    runtimeOnly("com.h2database:h2")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
}
