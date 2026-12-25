package app.tvguard.scan

import app.tvguard.device.InstalledPackage
import app.tvguard.threatdb.Confidence
import app.tvguard.threatdb.Indicator
import app.tvguard.threatdb.Source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private const val FORMAT_VERSION_KEY = "formatVersion"

// Written beside the current file, synced, then swapped, so a power cut never leaves half a file.
internal fun writeStored(file: File, formatVersion: Int, content: JSONObject) {
    val newFile = File("${file.path}.new")
    FileOutputStream(newFile).use {
        it.write(content.put(FORMAT_VERSION_KEY, formatVersion).toString().toByteArray())
        it.fd.sync()
    }
    Files.move(newFile.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}

/** Null if there is no file. A damaged file, or one in another format, is recorded and also gives null. */
internal fun <T> readStored(
    file: File,
    formatVersion: Int,
    recordError: (Exception) -> Unit,
    parse: (JSONObject) -> T,
): T? {
    if (!file.exists()) return null
    return try {
        val content = JSONObject(file.readText())
        val foundVersion = content.getInt(FORMAT_VERSION_KEY)
        require(foundVersion == formatVersion) { "${file.name} has unknown format version $foundVersion" }
        parse(content)
    } catch (e: Exception) {
        recordError(e)
        null
    }
}

internal fun InstalledPackage.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("versionName", versionName)
    .put("isSystemApp", isSystemApp)
    .put("versionCode", versionCode)

internal fun JSONObject.toInstalledPackage() = InstalledPackage(
    name = getString("name"),
    versionName = textOrNull("versionName"),
    isSystemApp = getBoolean("isSystemApp"),
    versionCode = getLong("versionCode"),
)

internal fun Finding.toJson() = JSONObject()
    .put("installedPackage", installedPackage.toJson())
    .put("indicator", indicator.toJson())

internal fun JSONObject.toFinding() = Finding(
    installedPackage = getJSONObject("installedPackage").toInstalledPackage(),
    indicator = getJSONObject("indicator").toIndicator(),
)

private fun Indicator.toJson() = JSONObject()
    .put("id", id)
    .put("packageName", packageName)
    .put("families", JSONArray(families))
    .put("confidence", confidence.name)
    .put("note", note)
    .put("sources", sources.toJsonArray { it.toJson() })

private fun JSONObject.toIndicator(): Indicator {
    val families = getJSONArray("families")
    return Indicator(
        id = getString("id"),
        packageName = getString("packageName"),
        families = List(families.length()) { families.getString(it) },
        confidence = Confidence.valueOf(getString("confidence")),
        note = textOrNull("note"),
        sources = getJSONArray("sources").mapObjects { it.toSource() },
    )
}

private fun Source.toJson() = JSONObject().put("id", id).put("name", name).put("url", url)

private fun JSONObject.toSource() = Source(getString("id"), getString("name"), getString("url"))

internal fun JSONObject.textOrNull(key: String): String? = if (isNull(key)) null else getString(key)

internal fun <T> List<T>.toJsonArray(transform: (T) -> JSONObject) = JSONArray(map(transform))

internal fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
    List(length()) { transform(getJSONObject(it)) }
