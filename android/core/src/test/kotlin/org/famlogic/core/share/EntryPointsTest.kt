package org.famlogic.core.share

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryPointsTest {
    @Test fun onlyTheExactActionOpensQuickAdd() {
        assertTrue(EntryPoints.wantsQuickAdd("org.famlogic.launcher.action.QUICK_ADD"))
        assertFalse(EntryPoints.wantsQuickAdd(null))
        assertFalse(EntryPoints.wantsQuickAdd("org.famlogic.launcher.action.QUICK_ADD "))
        assertFalse(EntryPoints.wantsQuickAdd("android.intent.action.MAIN"))
    }
}
