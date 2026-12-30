package com.mochyy.mochymusic.core.updater

// a release is x.y.z, a nightly adds a fourth number counting up from the release it was built on (8.3.2.1, 8.3.2.2, then 8.3.3)
data class FullVersion(
    val major: Int = 0,
    val minor: Int = 0,
    val patch: Int = 0,
    val buildNumber: Int = 0,
    val nightly: Int = 0,
) : Comparable<FullVersion> {
    override fun compareTo(other: FullVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        if (nightly != other.nightly) return nightly.compareTo(other.nightly)
        return buildNumber.compareTo(other.buildNumber)
    }

    // what people read: 8.3.2, 8.3.2.4 for a nightly
    val name: String get() = if (nightly > 0) "$major.$minor.$patch.$nightly" else "$major.$minor.$patch"
}

private val VersionRegex = Regex("""(\d+)\.(\d+)(?:\.(\d+))?(?:\.(\d+))?""")
private val BuildNumberRegex = Regex("""(?:build#|\(#|#|\()(\d+)\)?""", RegexOption.IGNORE_CASE)

fun parseFullVersion(text: String): FullVersion {
    val version = VersionRegex.find(text)?.groupValues
    val buildNumber = BuildNumberRegex.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    return FullVersion(
        major = version?.get(1)?.toIntOrNull() ?: 0,
        minor = version?.get(2)?.toIntOrNull() ?: 0,
        patch = version?.getOrNull(3)?.toIntOrNull() ?: 0,
        buildNumber = buildNumber,
        nightly = version?.getOrNull(4)?.toIntOrNull() ?: 0,
    )
}

internal fun isBetaBuild(name: String): Boolean =
    name.substringBefore(' ').split('.', '-').any { it.equals("beta", ignoreCase = true) }

internal fun displayReleaseVersion(tag: String, version: FullVersion): String {
    val label = tag.removePrefix("v").takeIf {
        it.matches(Regex("""[0-9]+[.][0-9]+[.]BETA(?:[.](?:[0-9]+(?:[.][0-9]+)?|END))?""")) &&
            parseFullVersion(it) == version.copy(buildNumber = 0)
    } ?: version.name
    return if (version.buildNumber > 0) "$label (${version.buildNumber})" else label
}

internal fun archiveMatchesRelease(inside: String, release: String): Boolean {
    val apk = parseFullVersion(inside)
    val expected = parseFullVersion(release)
    return apk.major > 0 && (apk == expected ||
        (expected.buildNumber == 0 && apk.copy(buildNumber = 0) == expected))
}
