plugins {
    java
}

group = "com.wilton"
version = "0.0.1-SNAPSHOT"
java.sourceCompatibility = JavaVersion.VERSION_17
java.targetCompatibility = JavaVersion.VERSION_17

dependencies {
    implementation(platform("com.google.cloud:libraries-bom:26.28.0"))
    implementation(platform("com.netflix.graphql.dgs:graphql-dgs-platform-dependencies:8.2.1"))
}

tasks.withType<Test> {
    useJUnitPlatform()
}