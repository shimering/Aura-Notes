package com.auranotes.android

import com.auranotes.android.core.data.SyncWireJson
import com.auranotes.android.core.model.AppSettings
import com.auranotes.android.core.model.AppThemeMode
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokePoint
import com.auranotes.android.feature.sync.SyncLogic
import com.auranotes.android.feature.sync.SyncSettingsWire
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLogicTest {

    private fun sampleNote(
        id: String,
        title: String,
        updatedAt: Long,
        strokes: Int = 0,
        content: String = ""
    ): Note = Note(
        id = id,
        title = title,
        createdAt = 1_700_000_000_000L,
        updatedAt = updatedAt,
        content = content,
        inkStrokes = List(strokes) { idx ->
            Stroke(
                id = "s-$id-$idx",
                points = listOf(StrokePoint(idx * 10.0, 10.0, 0.5, 100L)),
                color = "#1e293b",
                width = 4.0,
                tool = PenTool.FOUNTAIN
            )
        }
    )

    @Test
    fun generatedVaultKeyMatchesWorkerPattern() {
        val key = SyncLogic.generateRandomVaultKey()
        assertTrue("Key $key must start with aura-sync-", key.startsWith("aura-sync-"))
        assertTrue("Key $key must pass Worker regex", SyncLogic.isValidVaultKey(key))
        assertFalse(SyncLogic.isValidVaultKey("short"))
        assertFalse(SyncLogic.isValidVaultKey("bad space key"))
    }

    @Test
    fun wireJsonAlwaysIncludesWorkerRequiredFields() {
        val blank = sampleNote("n1", "Blank", 1_700_000_001_000L)
        val wire = SyncWireJson.encodeToString(blank)
        assertTrue("Worker validateNote requires content", wire.contains("\"content\":\"\""))
        assertTrue("Worker validateNote requires inkStrokes", wire.contains("\"inkStrokes\":[]"))
        assertTrue("Worker validateNote requires tags", wire.contains("\"tags\":[]"))
    }

    @Test
    fun mergeNotesUsesLwwAndStrokeCountTieBreakerAndTombstones() {
        val localA = sampleNote("a", "Local Newer", 2000L, strokes = 1)
        val remoteA = sampleNote("a", "Remote Older", 1000L, strokes = 5)

        val localTie = sampleNote("b", "Tie Empty", 3000L, strokes = 0)
        val remoteTie = sampleNote("b", "Tie With Ink", 3000L, strokes = 3)

        val deletedNote = sampleNote("c", "Deleted", 1500L)
        val tombstones = mapOf("c" to 2500L)

        val merged = SyncLogic.mergeNotes(
            localNotes = listOf(localA, localTie, deletedNote),
            remoteNotes = listOf(remoteA, remoteTie, deletedNote),
            deletedTombstones = tombstones
        )

        assertEquals(2, merged.size)
        val byId = merged.associateBy { it.id }
        assertEquals("Local Newer", byId["a"]?.title)
        assertEquals("Tie With Ink", byId["b"]?.title)
        assertFalse(byId.containsKey("c"))
    }

    @Test
    fun mergeSettingsRespectsSyncPreferencesAndRetainsLocalVaultKey() {
        val local = AppSettings(
            theme = AppThemeMode.LIGHT,
            stylusOnly = true,
            syncVaultKey = "aura-sync-local-1234",
            syncThemeAndLayout = true,
            syncStylusPrefs = false,
            updatedAt = 1000L
        )
        val remote = SyncSettingsWire(
            theme = AppThemeMode.DARK,
            stylusOnly = false,
            syncVaultKey = "aura-sync-other-9999",
            updatedAt = 5000L
        )
        val merged = SyncLogic.mergeSettings(local, remote)
        assertEquals(AppThemeMode.DARK, merged.theme)
        assertTrue("syncStylusPrefs=false should preserve local stylusOnly", merged.stylusOnly)
        assertEquals("aura-sync-local-1234", merged.syncVaultKey)
    }

    @Test
    fun backupJsonAndMarkdownRoundTripCleanly() {
        val notes = listOf(sampleNote("n1", "Meeting", 2000L, strokes = 2, content = "<p>Hello <b>world</b></p>"))
        val json = SyncLogic.exportVaultJson(notes, AppSettings())
        val parsed = SyncLogic.parseVaultJson(json)
        assertEquals(1, parsed.notes.size)
        assertEquals("Meeting", parsed.notes.first().title)
        assertEquals(2, parsed.notes.first().inkStrokes.size)

        val md = SyncLogic.exportAllNotesMarkdown(notes)
        assertTrue(md.contains("# Meeting"))
        assertTrue(md.contains("Hello world"))
        assertTrue(md.contains("2 handwritten stroke(s)"))
    }

    @Test
    fun pruneTombstonesDropsEntriesOlderThan90Days() {
        val now = 10_000_000_000_000L
        val old = now - SyncLogic.TOMBSTONE_MAX_AGE_MS - 1000L
        val recent = now - 5000L
        val pruned = SyncLogic.pruneTombstones(mapOf("old" to old, "recent" to recent), now)
        assertFalse(pruned.containsKey("old"))
        assertTrue(pruned.containsKey("recent"))
    }
}
