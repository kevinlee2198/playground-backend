plugins {
    id("spring-conventions")
    id("playground-config")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-webflux")

    implementation(libs.apache.commons.collections)
    implementation(libs.apache.commons.lang3)

    // Google
    implementation(platform(libs.google.cloud.bom))
    implementation(libs.grpc)

    implementation(libs.cerbos)

    testImplementation("io.projectreactor:reactor-test")
}