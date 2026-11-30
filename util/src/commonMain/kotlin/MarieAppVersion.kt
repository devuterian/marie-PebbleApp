package coredevices.coreapp.util

fun marieAppRevision(name: String): Int? = Regex("(?:^|-)marie-ver([0-9]+)(?:\\.apk)?$")
    .find(name)?.groupValues?.get(1)?.toIntOrNull()

val APP_RELEASE_REPOSITORIES = listOf("devuterian/marie-PebbleApp", "devuterian/PebbleOAO")

fun validAppAsset(url: String, digest: String): Boolean =
    APP_RELEASE_REPOSITORIES.any { url.startsWith("https://github.com/$it/releases/download/") } &&
        Regex("sha256:[0-9a-f]{64}").matches(digest)
