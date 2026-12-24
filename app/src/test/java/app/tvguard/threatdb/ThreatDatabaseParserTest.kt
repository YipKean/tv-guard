package app.tvguard.threatdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreatDatabaseParserTest {
    @Test
    fun `reads every field the app uses`() {
        val database = ThreatDatabaseParser.parse(database(entry()))

        val source = Source("lab", "Test lab", "https://example.org/report")
        val expected = Indicator("one", "org.example.bad", listOf("Example"), Confidence.HIGH, null, listOf(source))
        assertEquals(ThreatDatabase(7, mapOf("org.example.bad" to expected)), database)
    }

    @Test
    fun `reads the note of an entry that needs review`() {
        val database = ThreatDatabaseParser.parse(
            database(entry(confidence = "review", extra = ""","note":"Shared name"""")),
        )

        val indicator = database.indicatorsByPackageName.getValue("org.example.bad")
        assertEquals(Confidence.REVIEW, indicator.confidence)
        assertEquals("Shared name", indicator.note)
    }

    @Test
    fun `rejects the whole file when anything is wrong`() {
        val invalidFiles = mapOf(
            "not JSON" to "<html>",
            "empty text" to "",
            "cut off" to database(entry()).dropLast(20),
            "unknown schema" to database(entry(), schemaVersion = 2),
            "version zero" to database(entry(), databaseVersion = 0),
            "no entries" to database(),
            "missing entries" to """{"schemaVersion":1,"databaseVersion":1,"sources":[]}""",
            "unknown type" to database(entry(type = "domain")),
            "hash as package" to database(entry(value = "a".repeat(64))),
            "space in package" to database(entry(value = "org.example.bad ")),
            "unknown confidence" to database(entry(confidence = "certain")),
            "review without note" to database(entry(confidence = "review")),
            "blank note" to database(entry(extra = ""","note":" """")),
            "no family" to database(entry(families = "")),
            "no source" to database(entry(sourceIds = "")),
            "unknown source" to database(entry(sourceIds = "\"elsewhere\"")),
            "repeated id" to database(entry(), entry(value = "org.example.other")),
            "repeated package" to database(entry(), entry(id = "two")),
            "source without https" to database(entry(), sourceUrl = "http://example.org"),
        )

        invalidFiles.forEach { (case, json) ->
            assertThrows(case, InvalidThreatDatabaseException::class.java) { ThreatDatabaseParser.parse(json) }
        }
    }

    @Test
    fun `test entry is added without losing the real ones`() {
        val database = ThreatDatabaseParser.parse(database(entry())).withTestIndicator("app.tvguard")

        assertTrue("org.example.bad" in database.indicatorsByPackageName)
        assertEquals(ThreatDatabase.TEST_INDICATOR_ID, database.indicatorsByPackageName.getValue("app.tvguard").id)
    }

    private fun database(
        vararg entries: String,
        schemaVersion: Int = 1,
        databaseVersion: Int = 7,
        sourceUrl: String = "https://example.org/report",
    ) = """{"schemaVersion":$schemaVersion,"databaseVersion":$databaseVersion,
        "sources":[{"id":"lab","name":"Test lab","url":"$sourceUrl"}],"entries":[${entries.joinToString(",")}]}"""

    private fun entry(
        id: String = "one",
        type: String = "package_name",
        value: String = "org.example.bad",
        confidence: String = "high",
        families: String = "\"Example\"",
        sourceIds: String = "\"lab\"",
        extra: String = "",
    ) = """{"id":"$id","type":"$type","value":"$value","confidence":"$confidence",
        "families":[$families],"sourceIds":[$sourceIds]$extra}"""
}
