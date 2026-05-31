plugins {
    id("java")
    id("application")
}

application {
    mainClass.set("com.estangi.fix.tester.Main")
}

group = "com.estangi.fix.tester"
version = "1.0-SNAPSHOT"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.quickfixj:quickfixj-all:2.3.1")

    testImplementation(platform("org.junit:junit-bom:6.0.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    manifest {
        attributes["Main-Class"] = "com.estangi.fix.tester.Main"
    }
}

// ── Standalone tasks ────────────────────────────────────────────────────────

tasks.register<JavaExec>("runServer") {
    group       = "fix"
    description = "Start the FIX acceptor server on port 9878 (Ctrl+C to stop)"
    classpath   = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.estangi.fix.tester.ServerMain")
    standardInput = System.`in`
}

tasks.register<JavaExec>("runClient1") {
    group       = "fix"
    description = "Run CLIENT1 scenario  (-Pscenario=path/to/file.fix  for a custom file)"
    classpath   = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.estangi.fix.tester.ClientMain")
    val scenario = project.findProperty("scenario")?.toString()
    args = if (scenario != null) listOf("CLIENT1", scenario) else listOf("CLIENT1")
}

tasks.register<JavaExec>("runClient2") {
    group       = "fix"
    description = "Run CLIENT2 scenario  (-Pscenario=path/to/file.fix  for a custom file)"
    classpath   = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.estangi.fix.tester.ClientMain")
    val scenario = project.findProperty("scenario")?.toString()
    args = if (scenario != null) listOf("CLIENT2", scenario) else listOf("CLIENT2")
}

tasks.register<JavaExec>("runWebClient1") {
    group       = "fix"
    description = "Start CLIENT1 with Web GUI at http://localhost:8080  (-PwebPort=NNNN to override)"
    classpath   = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.estangi.fix.tester.WebClientMain")
    val webPort = project.findProperty("webPort")?.toString()
    args = if (webPort != null) listOf("CLIENT1", webPort) else listOf("CLIENT1")
}

tasks.register<JavaExec>("runWebClient2") {
    group       = "fix"
    description = "Start CLIENT2 with Web GUI at http://localhost:8081  (-PwebPort=NNNN to override)"
    classpath   = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.estangi.fix.tester.WebClientMain")
    val webPort = project.findProperty("webPort")?.toString()
    args = if (webPort != null) listOf("CLIENT2", webPort) else listOf("CLIENT2")
}
