import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    id("spring-conventions")
    id("playground-config")
    alias(libs.plugins.gradle.modernizer)
}

dependencies {
    implementation(project(mapOf("path" to ":api")))
    implementation(project(mapOf("path" to ":common")))
    implementation(project(mapOf("path" to ":domain")))
    implementation(project(mapOf("path" to ":game")))

    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-cache")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-web")

    implementation(libs.cerbos)
    implementation(libs.netflix.dgs)
    implementation(libs.netflix.dgs.pagination)
    implementation(libs.spring.data.jpa.entity.graph)

    runtimeOnly("org.springframework.boot:spring-boot-devtools") // using developmentOnly breaks bootJar task for some reason

    // uncomment if want to use h2 in-memory db - be sure to comment out the application-yaml db stuff
//    runtimeOnly("com.h2database:h2")
    runtimeOnly("com.mysql:mysql-connector-j")

    testImplementation("org.springframework.graphql:spring-graphql-test")
    testImplementation("org.springframework.security:spring-security-test")
}

tasks.getByName<BootJar>("bootJar") {
    this.archiveBaseName.set("playground")
}