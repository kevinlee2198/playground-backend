plugins {
    id("spring-conventions")
    id("playground-config")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-webflux")

    implementation(libs.apache.commons.collections)

    // Google
    implementation(platform(libs.google.cloud.bom))
    implementation(libs.grpc)

    implementation(libs.cerbos)

    testImplementation("io.projectreactor:reactor-test")
}