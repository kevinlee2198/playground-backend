plugins {
	java
	id("org.springframework.boot") version "4.2.1"
	id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "8.12.0"
}

group = "com.wilton"
version = "0.0.1-SNAPSHOT"
description = "Sports app to play with friends"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(25)
	}
}

repositories {
	mavenCentral()
}

extra["springModulithVersion"] = "2.0.3"

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	implementation("org.springframework.boot:spring-boot-starter-data-jpa")
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.springframework.boot:spring-boot-starter-graphql")
	implementation("org.springframework.boot:spring-boot-starter-quartz")
	implementation("org.springframework.boot:spring-boot-starter-restclient")
	implementation("org.springframework.boot:spring-boot-starter-security")
	implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
	implementation("org.springframework.boot:spring-boot-starter-validation")
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	implementation("org.springframework.boot:spring-boot-starter-websocket")
	implementation("org.flywaydb:flyway-database-postgresql")
	implementation("org.springframework.modulith:spring-modulith-events-core")
	implementation("org.springframework.modulith:spring-modulith-starter-core")
	implementation("org.springframework.modulith:spring-modulith-starter-jpa")
	implementation("org.springframework.security:spring-security-messaging")

	implementation("io.micrometer:context-propagation")
	implementation("dev.cerbos:cerbos-sdk-java:0.20.1")
    // Declared because the Cerbos query-plan adapters import com.google.protobuf.Value. Spring Boot manages the
    // version so it always matches protobuf-java-util. It must be at least the protobuf version the Cerbos SDK's
    // generated classes were built with (4.35.1 for SDK 0.20.1); an older runtime fails every Cerbos check with
    // ProtobufRuntimeVersionException.
    implementation("com.google.protobuf:protobuf-java")
    implementation("com.bucket4j:bucket4j_jdk17-core:8.23.0")
    implementation("org.apache.httpcomponents.client5:httpclient5")
	implementation("org.hibernate.orm:hibernate-spatial") {
		exclude(group = "org.geolatte", module = "geom")
	}

	implementation(platform("software.amazon.awssdk:bom:2.41.23"))
	implementation("software.amazon.awssdk:s3")

	developmentOnly("org.springframework.boot:spring-boot-devtools")
	developmentOnly("org.springframework.boot:spring-boot-docker-compose")
	runtimeOnly("org.postgresql:postgresql")
	runtimeOnly("org.springframework.modulith:spring-modulith-actuator")
	runtimeOnly("org.springframework.modulith:spring-modulith-observability")
	testImplementation("com.drewnoakes:metadata-extractor:2.22.0")
	testImplementation("com.tngtech.archunit:archunit:1.5.1")
	testImplementation("io.grpc:grpc-stub")
	testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
	testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
	testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
	testImplementation("org.springframework.boot:spring-boot-starter-graphql-test")
	testImplementation("org.springframework.boot:spring-boot-starter-quartz-test")
	testImplementation("org.springframework.boot:spring-boot-starter-restclient-test")
	testImplementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server-test")
	testImplementation("org.springframework.boot:spring-boot-starter-security-test")
	testImplementation("org.springframework.boot:spring-boot-starter-validation-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testImplementation("org.springframework.boot:spring-boot-starter-websocket-test")
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.springframework.modulith:spring-modulith-starter-test")
	testImplementation("org.testcontainers:testcontainers-junit-jupiter")
	testImplementation("org.testcontainers:testcontainers-postgresql")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

dependencyManagement {
	imports {
		mavenBom("org.springframework.modulith:spring-modulith-bom:${property("springModulithVersion")}")
	}
}

tasks.named<Jar>("jar") {
	enabled = false
}

tasks.withType<Test> {
	useJUnitPlatform()
	maxHeapSize = "2g"
}

tasks.register<Test>("conventionsTest") {
	description = "Runs the tests that hold conventions about the schema, the policies, the database and the code."
	group = "verification"
	testClassesDirs = sourceSets.test.get().output.classesDirs
	classpath = sourceSets.test.get().runtimeClasspath
	useJUnitPlatform {
		includeTags("conventions")
	}
}

spotless {
    java {
        palantirJavaFormat("2.89.0")
        removeUnusedImports()
        endWithNewline()
    }
}

tasks.withType<JavaCompile> {
    dependsOn("spotlessApply")
}