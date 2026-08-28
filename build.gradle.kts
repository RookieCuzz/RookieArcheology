import org.gradle.api.tasks.bundling.Zip

plugins {
    java
}

group = "com.cuzz.rookiearcheology"
version = "0.1.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.momirealms.net/releases/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:${property("paperVersion")}")
    compileOnly("net.momirealms:craft-engine-core:${property("craftEngineVersion")}")
    compileOnly("net.momirealms:craft-engine-bukkit:${property("craftEngineVersion")}")

    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.yaml:snakeyaml:2.5")
    testImplementation("com.google.code.gson:gson:2.13.1")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    withSourcesJar()
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.release.set(21)
    }

    processResources {
        filteringCharset = "UTF-8"
        filesMatching("plugin.yml") {
            expand("version" to project.version)
        }
    }

    test {
        useJUnitPlatform()
    }

    jar {
        archiveBaseName.set("RookieArcheology")
        manifest.attributes["Implementation-Version"] = project.version
    }

    register<Zip>("distZip") {
        dependsOn(jar)
        archiveFileName.set("RookieArcheology-${project.version}-dist.zip")
        destinationDirectory.set(layout.buildDirectory.dir("distributions"))
        from(jar) {
            into("plugins")
        }
        from("craftengine-pack") {
            into("plugins/CraftEngine/resources/rookie_archeology")
        }
        from("README.md")
        from("SMOKE_TEST.md")
    }

    build {
        dependsOn("distZip")
    }
}
