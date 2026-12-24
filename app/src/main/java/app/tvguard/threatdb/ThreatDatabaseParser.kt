package app.tvguard.threatdb

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class InvalidThreatDatabaseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Reads the format in Spec.md section 4.2. One bad entry rejects the whole file: a partial list would look complete. */
object ThreatDatabaseParser {
    private const val SUPPORTED_SCHEMA_VERSION = 1
    private const val PACKAGE_NAME_TYPE = "package_name"
    private val packageNamePattern = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+""")

    fun parse(json: String): ThreatDatabase = try {
        readDatabase(JSONObject(json))
    } catch (e: JSONException) {
        throw InvalidThreatDatabaseException("The threat database is not valid JSON or misses a field", e)
    }

    private fun readDatabase(root: JSONObject): ThreatDatabase {
        val schemaVersion = root.getInt("schemaVersion")
        require(schemaVersion == SUPPORTED_SCHEMA_VERSION) { "Unknown schema version $schemaVersion" }
        val version = root.getInt("databaseVersion")
        require(version > 0) { "Database version $version is not positive" }

        val sources = root.getJSONArray("sources").objects().map(::readSource)
        requireUnique("source id", sources.map { it.id })
        val sourcesById = sources.associateBy { it.id }

        val indicators = root.getJSONArray("entries").objects().map { readIndicator(it, sourcesById) }
        require(indicators.isNotEmpty()) { "The database has no entries" }
        requireUnique("entry id", indicators.map { it.id })
        requireUnique("package name", indicators.map { it.packageName })
        return ThreatDatabase(version, indicators.associateBy { it.packageName })
    }

    private fun readSource(source: JSONObject): Source {
        val url = source.getString("url")
        require(url.startsWith("https://")) { "Source address $url is not https" }
        return Source(source.requiredText("id"), source.requiredText("name"), url)
    }

    private fun readIndicator(entry: JSONObject, sourcesById: Map<String, Source>): Indicator {
        val id = entry.requiredText("id")
        val type = entry.getString("type")
        require(type == PACKAGE_NAME_TYPE) { "Entry $id has unknown type $type" }
        val packageName = entry.getString("value")
        require(packageNamePattern.matches(packageName)) { "Entry $id has invalid package name $packageName" }

        val confidence = when (val value = entry.getString("confidence")) {
            "high" -> Confidence.HIGH
            "review" -> Confidence.REVIEW
            else -> throw InvalidThreatDatabaseException("Entry $id has unknown confidence $value")
        }
        val note = if (entry.has("note")) entry.requiredText("note") else null
        require(confidence == Confidence.HIGH || note != null) { "Entry $id needs a note saying why it needs review" }

        val families = entry.getJSONArray("families").strings()
        require(families.isNotEmpty()) { "Entry $id has no family" }
        val sourceIds = entry.getJSONArray("sourceIds").strings()
        require(sourceIds.isNotEmpty()) { "Entry $id has no source" }
        val sources = sourceIds.map { sourceId ->
            sourcesById[sourceId] ?: throw InvalidThreatDatabaseException("Entry $id has unknown source $sourceId")
        }
        return Indicator(id, packageName, families, confidence, note, sources)
    }

    private fun require(condition: Boolean, message: () -> String) {
        if (!condition) throw InvalidThreatDatabaseException(message())
    }

    private fun requireUnique(what: String, values: List<String>) {
        val repeated = values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        require(repeated.isEmpty()) { "Repeated $what: $repeated" }
    }

    private fun JSONObject.requiredText(key: String): String {
        val text = getString(key)
        require(text.isNotBlank()) { "Field $key is empty" }
        return text
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

    private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
}
