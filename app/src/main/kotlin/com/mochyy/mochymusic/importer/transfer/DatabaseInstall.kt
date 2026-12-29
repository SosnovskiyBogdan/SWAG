package com.mochyy.mochymusic.importer.transfer

import java.io.File

/** Staging and databases live on the same Android data volume. */
internal fun installStagedDatabase(target: File, staged: File) {
    check(staged.isFile && staged.length() > 0 && staged != target)
    for (suffix in listOf("-wal", "-shm", "-journal")) {
        val sidecar = File(target.path + suffix)
        check(!sidecar.exists() || sidecar.delete())
    }
    check(staged.renameTo(target)) { "Не удалось заменить базу данных" }
}
