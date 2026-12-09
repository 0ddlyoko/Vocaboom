package me.oddlyoko.vocaboom.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class AtomicFilesTest {
    @Test
    fun `atomic write replaces the file and leaves no temp file`(@TempDir dir: Path) {
        val file = dir.resolve("teams.json")
        Files.writeString(file, "old")
        file.writeStringAtomically("new")
        assertEquals("new", Files.readString(file))
        assertFalse(Files.exists(dir.resolve("teams.json.tmp")))
    }

    @Test
    fun `broken copy keeps the unreadable content`(@TempDir dir: Path) {
        val file = dir.resolve("teams.json")
        Files.writeString(file, "{trunc")
        assertEquals("{trunc", Files.readString(file.keepBrokenCopy()))
    }
}
