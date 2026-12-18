plugins {
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.serialization") version "2.3.21"
    id("io.ktor.plugin") version "3.6.2"
}

group = "com.tradedash"
version = "0.0.1-SNAPSHOT"

kotlin { jvmToolchain(21) }

application { mainClass.set("com.tradedash.ApplicationKt") }

ktor { fatJar { archiveFileName.set("app.jar") } }

repositories { mavenCentral() }

val ktorVersion = "3.6.2"
val koinVersion = "4.2.2"
val exposedVersion = "1.6.2"

dependencies {
    // HTTP server (inbound REST adapter)
    implementation("io.ktor:ktor-server-core:$ktorVersion")
    implementation("io.ktor:ktor-server-netty:$ktorVersion")
    implementation("io.ktor:ktor-server-config-yaml:$ktorVersion")
    implementation("io.ktor:ktor-server-content-negotiation:$ktorVersion")
    implementation("io.ktor:ktor-server-status-pages:$ktorVersion")
    implementation("io.ktor:ktor-server-cors:$ktorVersion")
    implementation("io.ktor:ktor-server-call-logging:$ktorVersion")
    implementation("io.ktor:ktor-server-call-id:$ktorVersion")
    implementation("io.ktor:ktor-server-swagger:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")

    // HTTP client (IBKR Flex outbound adapter)
    implementation("io.ktor:ktor-client-core:$ktorVersion")
    implementation("io.ktor:ktor-client-cio:$ktorVersion")

    // Dependency injection
    implementation("io.insert-koin:koin-ktor:$koinVersion")
    implementation("io.insert-koin:koin-logger-slf4j:$koinVersion")

    // Persistence: Exposed over R2DBC at runtime, Flyway over JDBC for migrations at startup
    implementation("org.jetbrains.exposed:exposed-core:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-r2dbc:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-java-time:$exposedVersion")
    implementation("org.postgresql:r2dbc-postgresql:1.1.3.RELEASE")
    implementation("io.r2dbc:r2dbc-pool:1.0.2.RELEASE")
    implementation("org.flywaydb:flyway-core:11.20.3")
    implementation("org.flywaydb:flyway-database-postgresql:11.20.3")
    runtimeOnly("org.postgresql:postgresql:42.7.15")

    implementation("at.favre.lib:bcrypt:0.10.2")
    implementation("com.cronutils:cron-utils:9.2.1")
    implementation("org.apache.commons:commons-csv:1.12.0")
    implementation("ch.qos.logback:logback-classic:1.5.32")
    // Keeps the MDC (correlation ID) across coroutine suspension points outside HTTP calls, e.g. the scheduler
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-slf4j:1.11.0")

    testImplementation(kotlin("test"))
    testImplementation("io.ktor:ktor-server-test-host:$ktorVersion")
    testImplementation("io.ktor:ktor-client-content-negotiation:$ktorVersion")
    testImplementation("io.insert-koin:koin-test:$koinVersion")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testImplementation("org.testcontainers:junit-jupiter:1.21.4")
    testImplementation("org.testcontainers:postgresql:1.21.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> { useJUnitPlatform() }

// Serve the hand-written OpenAPI spec (backend/openapi.yaml) at /swagger-ui
tasks.processResources { from("openapi.yaml") }

// `gradle run` (or the "Backend (debug)" IntelliJ run configuration): runs the backend on this machine
// against the Docker postgres on localhost. Settings come from the root .env; variables already set
// in the environment (e.g. by the run configuration) win. Values are never printed.
tasks.named<JavaExec>("run") {
    val envFile = rootProject.file("../.env")
    if (envFile.isFile) {
        envFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
            .forEach { line ->
                val key = line.substringBefore("=").trim()
                val value = line.substringAfter("=").trim().removeSurrounding("\"").removeSurrounding("'")
                if (System.getenv(key) == null) environment(key, value)
            }
    }
    val db = (environment["POSTGRES_DB"] as String?) ?: "tradedash"
    if (System.getenv("DATABASE_R2DBC_URL") == null) environment("DATABASE_R2DBC_URL", "r2dbc:postgresql://localhost:5432/$db")
    if (System.getenv("DATABASE_JDBC_URL") == null) environment("DATABASE_JDBC_URL", "jdbc:postgresql://localhost:5432/$db")
    // Coroutine names in thread names (e.g. "@broker-sync-scheduler#2"); UseSVE=0 avoids a JVM crash on Apple M4.
    jvmArgs("-Dkotlinx.coroutines.debug", "-XX:UseSVE=0")
}
