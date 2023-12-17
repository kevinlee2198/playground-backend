plugins {
    id("spring-conventions")
    id("playground-config")
}

dependencies {
    implementation(project(mapOf("path" to ":common")))

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-web")

    implementation(libs.apache.commons.collections)
}