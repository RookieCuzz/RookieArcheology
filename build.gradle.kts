import org.gradle.api.tasks.bundling.Zip

plugins {
    java
}

group = "com.cuzz.rookiearcheology"
version = "0.2.0"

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
    testImplementation("org.xerial:sqlite-jdbc:3.47.0.0")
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
        inputs.file("src/main/resources/config.yml")
        inputs.dir("craftengine-pack")
    }

    jar {
        archiveBaseName.set("RookieArcheology")
        manifest.attributes["Implementation-Version"] = project.version
    }

    register<Zip>("distZip") {
        dependsOn(jar, test)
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
        from("CONFIGURATION.md")
        from("DEFAULT_SETUP.md")
        from("DEFAULT_CONFIG_VERIFICATION.md")
        from("UPGRADING.md")
        from("TEST_EVIDENCE.md")
        from("src/main/resources/config.yml") {
            into("plugins/RookieArcheology")
            rename { "config.example.yml" }
        }
        from("e2e/mineflayer/evidence-v2") {
            into("test-evidence/mineflayer")
            exclude("archive/**")
        }
        from("e2e/mineflayer/evidence-defaults") {
            into("test-evidence/defaults")
            exclude("archive/**")
        }
        from("build/test-results/test") {
            into("test-evidence/unit")
            include("TEST-*.xml")
        }
    }

    register<Zip>("packZip") {
        archiveFileName.set("RookieArcheology-${project.version}-craftengine-pack.zip")
        destinationDirectory.set(layout.buildDirectory.dir("distributions"))
        from("craftengine-pack") { into("rookie_archeology") }
    }

    register<Copy>("defaultConfig") {
        from("src/main/resources/config.yml")
        into(layout.buildDirectory.dir("distributions"))
        rename { "RookieArcheology-${project.version}-config.yml" }
    }

    build {
        dependsOn("distZip")
        dependsOn("packZip")
        dependsOn("defaultConfig")
    }
}
