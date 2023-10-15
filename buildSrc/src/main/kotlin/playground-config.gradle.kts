plugins {
    java
}

group = "com.wilton"
version = "0.0.1-SNAPSHOT"
java.sourceCompatibility = JavaVersion.VERSION_17
java.targetCompatibility = JavaVersion.VERSION_17

dependencies {
}

tasks.withType<Test> {
    useJUnitPlatform()
}