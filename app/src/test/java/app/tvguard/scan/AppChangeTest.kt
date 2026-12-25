package app.tvguard.scan

import app.tvguard.device.InstalledPackage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class AppChangeTest {
    private val time = Instant.parse("2026-12-25T10:00:00Z")

    @Test
    fun `reports installed, updated, and removed apps, in that order and then by name`() {
        val before = listOf(
            app("org.example.z.gone", "1.0", isSystemApp = true),
            app("org.example.a.gone", "1.1"),
            app("org.example.b.updated", "2.0", code = 2, isSystemApp = true),
        )
        val after = listOf(
            app("org.example.z.new", "3.0"),
            app("org.example.b.updated", "2.1", code = 3, isSystemApp = true),
            app("org.example.a.new", "4.0", isSystemApp = true),
        )

        assertEquals(
            listOf(
                change(AppChangeKind.INSTALLED, "org.example.a.new", isSystemApp = true, newVersion = "4.0"),
                change(AppChangeKind.INSTALLED, "org.example.z.new", newVersion = "3.0"),
                change(AppChangeKind.UPDATED, "org.example.b.updated", isSystemApp = true, "2.0", "2.1"),
                change(AppChangeKind.REMOVED, "org.example.a.gone", oldVersion = "1.1"),
                change(AppChangeKind.REMOVED, "org.example.z.gone", isSystemApp = true, oldVersion = "1.0"),
            ),
            changesBetween(before, after, OWN_PACKAGE, time),
        )
    }

    @Test
    fun `a new version code or a new version name alone is an update`() {
        val before = listOf(app("org.example.code", "1.0", code = 1), app("org.example.name", "1.0", code = 1))
        val after = listOf(app("org.example.code", "1.0", code = 2), app("org.example.name", null, code = 1))

        assertEquals(
            listOf(
                change(AppChangeKind.UPDATED, "org.example.code", oldVersion = "1.0", newVersion = "1.0"),
                change(AppChangeKind.UPDATED, "org.example.name", oldVersion = "1.0"),
            ),
            changesBetween(before, after, OWN_PACKAGE, time),
        )
    }

    @Test
    fun `an unchanged app and TV Guard's own update are not listed`() {
        val before = listOf(app("org.example.same", "1.0"), app(OWN_PACKAGE, "1.0", code = 1))
        val after = listOf(app("org.example.same", "1.0"), app(OWN_PACKAGE, "2.0", code = 2))

        assertEquals(emptyList<AppChange>(), changesBetween(before, after, OWN_PACKAGE, time))
    }

    private fun app(name: String, version: String?, code: Long = 1, isSystemApp: Boolean = false) =
        InstalledPackage(name, version, isSystemApp, code)

    private fun change(
        kind: AppChangeKind,
        name: String,
        isSystemApp: Boolean = false,
        oldVersion: String? = null,
        newVersion: String? = null,
    ) = AppChange(kind, name, isSystemApp, oldVersion, newVersion, time)

    private companion object {
        const val OWN_PACKAGE = "app.tvguard"
    }
}
