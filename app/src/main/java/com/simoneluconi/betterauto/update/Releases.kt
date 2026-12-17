package com.simoneluconi.betterauto.update

import org.json.JSONArray

/**
 * A published version: its number (x.y.z) and its APK, with the size and SHA-256 (lowercase hex) GitHub lists for
 * it; null [apkSha256] when it lists none (files uploaded before GitHub started computing them).
 */
data class Release(val version: String, val apkUrl: String, val apkSize: Long, val apkSha256: String? = null)

/** GitHub's list of releases, read without Android: pure, tested on the JVM. */
object Releases {
    private val TAG = Regex("""v?(\d+)\.(\d+)\.(\d+)""")

    /**
     * The newest release above [current] with an APK among its files, from GitHub's list of releases (JSON);
     * null when there is none. Pre-releases count (0.4.18 and older were published as such), drafts don't.
     */
    fun newest(json: String, current: String): Release? {
        val list = JSONArray(json)
        var best: Release? = null
        for (i in 0 until list.length()) {
            val release = list.optJSONObject(i) ?: continue
            if (release.optBoolean("draft")) continue
            val version = versionOf(release.optString("tag_name")) ?: continue
            if (compare(version, current) <= 0) continue
            if (best != null && compare(version, best.version) <= 0) continue
            val assets = release.optJSONArray("assets") ?: continue
            val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: continue
            val url = apk.optString("browser_download_url").takeIf { it.startsWith("https://") } ?: continue
            best = Release(version, url, apk.optLong("size"), sha256Of(apk.optString("digest")))
        }
        return best
    }

    private val SHA256 = Regex("""sha256:([0-9a-fA-F]{64})""")

    /** The hex of GitHub's "sha256:<hex>" digest of a file; null for none or another kind. */
    internal fun sha256Of(digest: String): String? = SHA256.matchEntire(digest.trim())?.groupValues?.get(1)?.lowercase()

    private val NAME = Regex("""[A-Za-z0-9_.-]+""")

    /**
     * "owner/name" from what the user typed: "owner/name" itself or a GitHub address of the repository (any page
     * of it, ".git" at the end); null for anything else.
     */
    fun repositoryOf(text: String): String? {
        val path = text.trim()
            .removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .let { if (it.startsWith("github.com/", ignoreCase = true)) it.substring("github.com/".length) else it }
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.size < 2 || (parts.size > 2 && "github.com" !in text.lowercase())) return null
        val owner = parts[0]
        val name = parts[1].removeSuffix(".git")
        if (!NAME.matches(owner) || !NAME.matches(name) || owner.all { it == '.' } || name.all { it == '.' }) return null
        return "$owner/$name"
    }

    /** "v1.2.3" or "1.2.3" as "1.2.3"; null for any other tag. */
    internal fun versionOf(tag: String): String? =
        TAG.matchEntire(tag.trim())?.groupValues?.drop(1)?.joinToString(".") { it.toInt().toString() }

    /** Compares two x.y.z versions by their numbers (0.4.10 is above 0.4.9). */
    internal fun compare(a: String, b: String): Int {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }
}
