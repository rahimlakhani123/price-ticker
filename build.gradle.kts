plugins {
    java
    id("com.github.johnrengelman.shadow") version "8.1.1"
}

group = "com.example"
version = "1.0-SNAPSHOT"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

repositories {
    mavenCentral()
}

val jettyVersion  = "11.0.20"
val jerseyVersion = "3.1.5"

dependencies {
    // Embedded Jetty
    implementation("org.eclipse.jetty:jetty-server:$jettyVersion")
    implementation("org.eclipse.jetty:jetty-servlet:$jettyVersion")

    // Jersey — for the HTTP POST /api/subscriptions endpoint
    implementation("org.glassfish.jersey.containers:jersey-container-servlet-core:$jerseyVersion")
    implementation("org.glassfish.jersey.inject:jersey-hk2:$jerseyVersion")
    implementation("org.glassfish.jersey.media:jersey-media-json-jackson:$jerseyVersion")

    // Jakarta WebSocket (server + client)
    implementation("org.eclipse.jetty.websocket:websocket-jakarta-server:$jettyVersion")
    implementation("org.eclipse.jetty.websocket:websocket-jakarta-client:$jettyVersion")
    implementation("jakarta.websocket:jakarta.websocket-api:2.1.0")

    // Jackson — JSON for REST + WebSocket encoders/decoders
    implementation("com.fasterxml.jackson.core:jackson-databind:2.17.0")
}

tasks.jar {
    manifest {
        attributes["Main-Class"] = "com.example.Main"
    }
}

tasks.shadowJar {
    mergeServiceFiles()
    archiveClassifier.set("")
}
