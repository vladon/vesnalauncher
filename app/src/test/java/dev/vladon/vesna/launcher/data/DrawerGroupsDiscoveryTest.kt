package dev.vladon.vesna.launcher.data

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrawerGroupsDiscoveryTest {
    @Test
    fun publicCategoriesAreMappedWithoutGuessingPersonalInterests() {
        assertEquals(DrawerSmartCategory.GAMES, drawerSmartCategory(ApplicationInfo.CATEGORY_GAME))
        assertEquals(DrawerSmartCategory.ENTERTAINMENT, drawerSmartCategory(ApplicationInfo.CATEGORY_VIDEO))
        assertEquals(DrawerSmartCategory.SOCIAL, drawerSmartCategory(ApplicationInfo.CATEGORY_SOCIAL))
        assertEquals(DrawerSmartCategory.TRAVEL, drawerSmartCategory(ApplicationInfo.CATEGORY_MAPS))
        assertNull(drawerSmartCategory(ApplicationInfo.CATEGORY_UNDEFINED))
        assertNull(drawerSmartCategory(ApplicationInfo.CATEGORY_PRODUCTIVITY))
    }
}
