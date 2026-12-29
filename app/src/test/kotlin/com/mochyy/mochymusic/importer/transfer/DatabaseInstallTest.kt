package com.mochyy.mochymusic.importer.transfer

import org.junit.Test
import java.nio.file.Files

class DatabaseInstallTest {
    @Test fun failedRestoreKeepsLibrary() {
        val dir = Files.createTempDirectory("restore").toFile()
        try {
            val old = dir.resolve("live.db").apply { writeText("old") }
            val staged = dir.resolve("new.db").apply { createNewFile() }
            check(runCatching { installStagedDatabase(old, staged) }.isFailure)
            check(old.readText() == "old")
            staged.writeText("new")
            val wal = dir.resolve("live.db-wal").apply { writeText("stale") }
            installStagedDatabase(old, staged)
            check(old.readText() == "new" && !wal.exists() && !staged.exists())
        } finally { dir.deleteRecursively() }
    }
}
