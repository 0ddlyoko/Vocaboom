import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("fabric-loom") version "1.19.7"
    kotlin("jvm") version "2.4.20"
}

val modVersion = property("mod_version") as String
val minecraftVersion = property("minecraft_version") as String
val fabricKotlinVersion = property("fabric_kotlin_version") as String
val voskVersion = property("vosk_version") as String

version = "$modVersion+mc$minecraftVersion"
group = property("maven_group") as String

base {
    archivesName = property("archives_base_name") as String
}

repositories {
    maven("https://maven.maxhenkel.de/repository/public")
}

loom {
    splitEnvironmentSourceSets()

    mods {
        register("vocaboom") {
            sourceSet(sourceSets["main"])
            sourceSet(sourceSets["client"])
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_version")}")
    modImplementation("net.fabricmc:fabric-language-kotlin:$fabricKotlinVersion")
    include("net.fabricmc:fabric-language-kotlin:$fabricKotlinVersion")

    compileOnly("de.maxhenkel.voicechat:voicechat-api:${property("voicechat_api_version")}")
    implementation("com.alphacephei:vosk:$voskVersion")
    include("com.alphacephei:vosk:$voskVersion")

    testImplementation(platform("org.junit:junit-bom:${property("junit_version")}"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    target.compilations.named("test") {
        associateWith(target.compilations.getByName("client"))
    }
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
        freeCompilerArgs.add("-Xjdk-release=21")
    }
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    inputs.property("version", modVersion)
    filesMatching("fabric.mod.json") {
        expand("version" to modVersion)
    }
}

tasks.jar {
    from("LICENSE")
}
