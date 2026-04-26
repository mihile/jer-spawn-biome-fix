plugins {
    id("dev.architectury.loom") version "1.7-SNAPSHOT"
    id("architectury-plugin") version "3.4-SNAPSHOT"
}

val minecraftVersion: String by extra
val neoforgeVersion: String by extra
val mappingsParchmentMinecraftVersion: String by extra
val mappingsParchmentVersion: String by extra
val modId: String by extra
val modName: String by extra
val modVersion: String by extra
val modGroup: String by extra
val modAuthors: String by extra
val modDescription: String by extra

version = modVersion
group = modGroup

base {
    archivesName.set("JERSpawnBiomeFix-NeoForge-$minecraftVersion")
}

architectury {
    minecraft = minecraftVersion
    platformSetupLoomIde()
    neoForge()
}

loom {
    silentMojangMappingsLicense()
}

repositories {
    maven("https://maven.neoforged.net/releases/")
    maven("https://maven.parchmentmc.org/")
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    mappings(loom.layered {
        officialMojangMappings()
        parchment("org.parchmentmc.data:parchment-$mappingsParchmentMinecraftVersion:$mappingsParchmentVersion@zip")
    })
    modCompileOnly("net.neoforged:neoforge:$neoforgeVersion")
    compileOnly("net.neoforged.fancymodloader:loader:4.0.31")
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(21)
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.withType<ProcessResources> {
    inputs.property("modId", modId)
    inputs.property("modName", modName)
    inputs.property("version", modVersion)
    inputs.property("authors", modAuthors)
    inputs.property("description", modDescription)

    filesMatching("META-INF/neoforge.mods.toml") {
        expand(
            mapOf(
                "modId" to modId,
                "modName" to modName,
                "version" to modVersion,
                "authors" to modAuthors,
                "description" to modDescription,
            )
        )
    }
}

tasks.withType<AbstractArchiveTask> {
    isReproducibleFileOrder = true
    isPreserveFileTimestamps = false
}

tasks.named("remapJar") {
    enabled = false
}

tasks.named<Jar>("jar") {
    archiveClassifier.set(null as String?)
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
}

val releaseJar = tasks.register<Copy>("releaseJar") {
    dependsOn(tasks.named("jar"))
    from(layout.buildDirectory.file("libs/JERSpawnBiomeFix-NeoForge-$minecraftVersion-$modVersion-dev.jar"))
    into(layout.buildDirectory.dir("release"))
    rename { "JERSpawnBiomeFix-NeoForge-$minecraftVersion-$modVersion.jar" }
}

tasks.named("build") {
    dependsOn(releaseJar)
}
