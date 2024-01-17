plugins {
    id("spring-conventions")
    id("playground-config")
}

dependencies {
    implementation(project(mapOf("path" to ":common")))
    implementation(project(mapOf("path" to ":domain")))
    implementation(project(mapOf("path" to ":game")))

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-graphql")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-web")

    implementation(libs.apache.commons.collections)
    implementation(libs.netflix.dgs)
    implementation(libs.netflix.dgs.pagination)

    testImplementation("org.springframework.graphql:spring-graphql-test")
}