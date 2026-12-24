package app.tvguard.threatdb

enum class Confidence { HIGH, REVIEW }

data class Source(val id: String, val name: String, val url: String)

data class Indicator(
    val id: String,
    val packageName: String,
    val families: List<String>,
    val confidence: Confidence,
    val note: String?,
    val sources: List<Source>,
)

data class ThreatDatabase(val version: Int, val indicatorsByPackageName: Map<String, Indicator>) {
    /** Adds a harmless entry for [packageName], so a test scan has something to find. */
    fun withTestIndicator(packageName: String): ThreatDatabase {
        val testIndicator = Indicator(
            id = TEST_INDICATOR_ID,
            packageName = packageName,
            families = listOf("Fake threat"),
            confidence = Confidence.HIGH,
            note = "This is TV Guard itself. It is harmless.",
            sources = emptyList(),
        )
        return copy(indicatorsByPackageName = indicatorsByPackageName + (packageName to testIndicator))
    }

    companion object {
        const val TEST_INDICATOR_ID = "test"
    }
}
