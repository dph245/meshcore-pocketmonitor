package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.rx.restoreScopeFlags
import org.junit.Assert.assertEquals
import org.junit.Test

class ScopeRestoreTest {
    @Test fun olderBackupCannotClearAnUnconfirmedOverride() {
        val live = mutableMapOf("A" to true, "B" to false, "C" to true)
        val backup = mapOf("A" to false, "B" to true, "D" to false)
        restoreScopeFlags(
            localDirty = { live.filterValues { it }.keys.toList() },
            replaceRows = { live.clear(); live.putAll(backup) },
            markDirty = { live[it] = true },
        )
        assertEquals(mapOf("A" to true, "B" to true, "C" to true, "D" to false), live)
    }
}
