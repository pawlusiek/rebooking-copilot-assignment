plugins {
    java
    groovy
    application
}

group = "com.rebooking"
version = "0.1.0"

repositories {
    mavenCentral()
}

// Source and bytecode level are Java 21 regardless of the JDK that runs the build.
tasks.withType<JavaCompile>().configureEach {
    options.release = 21
}

dependencies {
    // Only external runtime dependency: JSON parsing in the adapters.
    implementation("com.fasterxml.jackson.core:jackson-databind:2.18.2")

    testImplementation(platform("org.junit:junit-bom:5.10.3"))
    testImplementation(platform("org.spockframework:spock-bom:2.3-groovy-4.0"))
    testImplementation("org.spockframework:spock-core")
    testImplementation("org.apache.groovy:groovy:4.0.28")
    testImplementation("com.tngtech.archunit:archunit:1.3.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass = "com.rebooking.adapter.inbound.cli.CliMain"
}

tasks.test {
    useJUnitPlatform()
}

// ./gradlew serve [-Pport=8080]  : starts the REST adapter on the fixtures
tasks.register<JavaExec>("serve") {
    group = "application"
    description = "Starts the REST adapter (GET /health, POST /recommendations)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.rebooking.adapter.inbound.rest.RestMain"
    args(providers.gradleProperty("port").orElse("8080").get())
}

// ./gradlew generateData -Pbookings=10000 -Pseed=42 -PoutDir=data
tasks.register<JavaExec>("generateData") {
    group = "application"
    description = "Generates a larger synthetic dataset in the fixture format."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.rebooking.tools.DatasetGenerator"
    args(
        providers.gradleProperty("bookings").orElse("1000").get(),
        providers.gradleProperty("seed").orElse("42").get(),
        providers.gradleProperty("outDir").orElse("data").get()
    )
}
