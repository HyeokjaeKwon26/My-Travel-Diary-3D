package com.traveler.core.media

import java.io.File
import java.nio.file.Files
import org.junit.Test

class RouteRecoveryTest {
    @Test fun crashBeforeAndAfterCommitForRepairAndUndo() {
        val dir = Files.createTempDirectory("route-journal").toFile()
        try {
            val hash = "e".repeat(64)
            val key = "$hash.route"
            val target = File(dir, "$key.gz")
            val photo = File(dir, "$hash.undo").apply { writeText("photo") }
            for (commit in listOf(false, true)) for (undo in listOf(false, true)) {
                target.writeText("previous")
                val tx = MemoryRecovery(dir, key)
                tx.stage()
                if (undo) check(target.delete()) else target.writeText("replacement")
                repeat(2) {
                    MemoryRecovery.recover(dir) { found ->
                        check(found == key)
                        if (commit) tx.token else "uncommitted"
                    }
                }
                check(photo.readText() == "photo")
                when {
                    !commit -> check(target.readText() == "previous")
                    undo -> check(!target.exists())
                    else -> check(target.readText() == "replacement")
                }
            }
        } finally { dir.deleteRecursively() }
    }
}
