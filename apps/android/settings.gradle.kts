import groovy.json.JsonSlurper

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        // dev.yaqmc:amll-android is published to Maven Local by the sibling amll-android checkout.
        mavenLocal()
        google()
        mavenCentral()
    }
}

rootProject.name = "yaqmc-android"
include(":nativeApp")

val localProperties = java.util.Properties().apply {
    val propertiesFile = file("local.properties")
    if (propertiesFile.isFile) propertiesFile.inputStream().use { load(it) }
}

fun resolveRustlsVerifierMaven(repositoryRoot: java.io.File): String {
    val process = ProcessBuilder("cargo", "metadata", "--format-version", "1", "--locked")
        .directory(repositoryRoot)
        .redirectError(ProcessBuilder.Redirect.INHERIT)
        .start()
    val metadataText = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    check(process.waitFor() == 0) {
        "cargo metadata failed while locating the Android TLS verifier"
    }
    val metadata = JsonSlurper().parseText(metadataText) as? Map<*, *>
        ?: error("cargo metadata did not return a JSON object")
    val packages = metadata["packages"] as? List<*> ?: emptyList<Any>()
    val verifier = packages.filterIsInstance<Map<*, *>>()
        .firstOrNull { it["name"] == "rustls-platform-verifier-android" }
        ?: error("rustls-platform-verifier-android is missing from Cargo metadata")
    val manifestPath = verifier["manifest_path"] as? String
        ?: error("rustls-platform-verifier-android manifest_path is missing")
    val repository = java.io.File(manifestPath).parentFile.resolve("maven")
    require(repository.isDirectory) {
        "rustls Android Maven repository is missing: ${repository.absolutePath}"
    }
    return repository.absolutePath
}

val rustlsVerifierMaven = System.getenv("YAQMC_RUSTLS_VERIFIER_MAVEN_DIR")
    ?.takeIf { it.isNotBlank() }
    ?: localProperties.getProperty("yaqmc.rustlsVerifierMavenDir")?.takeIf { it.isNotBlank() }
    ?: resolveRustlsVerifierMaven(rootDir.resolve("../..").canonicalFile)

dependencyResolutionManagement.repositories.maven {
    name = "rustlsPlatformVerifier"
    url = uri(rustlsVerifierMaven)
}
