package dev.vladon.vesna.launcher.data

import android.content.pm.ApplicationInfo
import dev.vladon.vesna.launcher.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrawerGroupsDiscoveryTest {
    @Test
    fun publicCategoriesAreMappedWithoutGuessingPersonalInterests() {
        assertEquals(DrawerSmartCategory.GAMES, drawerSmartCategory(ApplicationInfo.CATEGORY_GAME))
        assertEquals(DrawerSmartCategory.ENTERTAINMENT, drawerSmartCategory(ApplicationInfo.CATEGORY_VIDEO))
        assertEquals(DrawerSmartCategory.ENTERTAINMENT, drawerSmartCategory(ApplicationInfo.CATEGORY_AUDIO))
        assertEquals(DrawerSmartCategory.SOCIAL, drawerSmartCategory(ApplicationInfo.CATEGORY_SOCIAL))
        assertEquals(DrawerSmartCategory.TRAVEL, drawerSmartCategory(ApplicationInfo.CATEGORY_MAPS))
        assertNull(drawerSmartCategory(ApplicationInfo.CATEGORY_UNDEFINED))
        assertNull(drawerSmartCategory(ApplicationInfo.CATEGORY_IMAGE))
        assertNull(drawerSmartCategory(ApplicationInfo.CATEGORY_PRODUCTIVITY))
    }

    @Test
    fun onlyCurrentUsersDefaultPhoneAndSmsBecomeSocialByPackage() {
        val resolver = DrawerCategoryResolver(42L, "example.calls", "example.texts")
        for (pkg in listOf("example.calls", "example.texts")) {
            val key = AppKey(pkg, "Main", 42L)
            assertEquals(DrawerSmartCategory.SOCIAL, resolver.resolve(key, ApplicationInfo.CATEGORY_UNDEFINED, 0))
            assertNull(resolver.resolve(key.copy(userSerial = 43L), ApplicationInfo.CATEGORY_UNDEFINED, ApplicationInfo.FLAG_HAS_CODE))
        }
        assertNull(resolver.resolve(AppKey("example.other", "Main", 42L), ApplicationInfo.CATEGORY_UNDEFINED, ApplicationInfo.FLAG_HAS_CODE))
    }

    @Test
    fun missingDefaultsOrUnknownPersonalSerialNeverMatch() {
        val key = AppKey("example.app", "Main", 10L)
        fun resolve(resolver: DrawerCategoryResolver) =
            resolver.resolve(key, ApplicationInfo.CATEGORY_PRODUCTIVITY, ApplicationInfo.FLAG_HAS_CODE)
        assertNull(resolve(DrawerCategoryResolver(10L, null, null)))
        assertNull(resolve(DrawerCategoryResolver(null, key.packageName, key.packageName)))
        assertEquals(DrawerSmartCategory.SOCIAL, resolve(DrawerCategoryResolver(10L, key.packageName, null)))
        assertEquals(DrawerSmartCategory.SOCIAL, resolve(DrawerCategoryResolver(10L, null, key.packageName)))
    }

    @Test
    fun exactPackageIdentitiesResolveToFinanceFoodAndShopping() {
        val resolver = DrawerCategoryResolver(10L, null, null)
        val expected = mapOf(
            "com.google.android.apps.walletnfcrel" to DrawerSmartCategory.FINANCE,
            "com.mcdonalds.app" to DrawerSmartCategory.FOOD,
            "com.amazon.mShop.android.shopping" to DrawerSmartCategory.SHOPPING,
        )
        for ((pkg, category) in expected) {
            assertEquals(
                category,
                resolver.resolve(AppKey(pkg, "Main", 10L), ApplicationInfo.CATEGORY_UNDEFINED, ApplicationInfo.FLAG_HAS_CODE),
            )
        }
        assertNull(
            resolver.resolve(
                AppKey("com.example.shopping.fake", "Main", 10L),
                ApplicationInfo.CATEGORY_UNDEFINED,
                ApplicationInfo.FLAG_HAS_CODE,
            ),
        )
    }

    @Test
    fun onlySocialHintRequiresExecutableCodeEvenOutsidePersonalProfile() {
        val resolver = DrawerCategoryResolver(10L, null, null)
        for (serial in listOf(10L, 11L)) {
            val key = AppKey("example.app", "Main", serial)
            assertNull(resolver.resolve(key, ApplicationInfo.CATEGORY_SOCIAL, ApplicationInfo.FLAG_SYSTEM))
            assertEquals(
                DrawerSmartCategory.SOCIAL,
                resolver.resolve(key, ApplicationInfo.CATEGORY_SOCIAL, ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_HAS_CODE),
            )
            assertEquals(DrawerSmartCategory.GAMES, resolver.resolve(key, ApplicationInfo.CATEGORY_GAME, 0))
        }
    }
}
