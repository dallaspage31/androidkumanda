package com.kumandan.tv

import com.kumandan.tv.adb.SonyDebloatCatalog
import com.kumandan.tv.core.AppConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SonyDebloatCatalogTest {

    @Test
    fun criticalProtectedPackagesNeverAppearInDebloatOrRestorableCatalogs() {
        val safePackages = SonyDebloatCatalog.SAFE_DEBLOAT_ENTRIES.map { it.packageName }.toSet()
        val partnerPackages = SonyDebloatCatalog.PARTNER_KEY_ENTRIES.map { it.packageName }.toSet()
        val optionalPackages = SonyDebloatCatalog.OPTIONAL_HEAVY_STREAMING_PACKAGES.map { it.packageName }.toSet()
        val restorableWithStock = SonyDebloatCatalog.allKnownRestorablePackages(AppConfig.STOCK_LAUNCHER_PACKAGES).toSet()
        val restorableEvenWithInjectedCritical = SonyDebloatCatalog.allKnownRestorablePackages(
            AppConfig.STOCK_LAUNCHER_PACKAGES + SonyDebloatCatalog.CRITICAL_PROTECTED_PACKAGES
        ).toSet()

        for (criticalPkg in SonyDebloatCatalog.CRITICAL_PROTECTED_PACKAGES) {
            assertFalse("Critical package $criticalPkg leaked into SAFE_DEBLOAT_ENTRIES", criticalPkg in safePackages)
            assertFalse("Critical package $criticalPkg leaked into PARTNER_KEY_ENTRIES", criticalPkg in partnerPackages)
            assertFalse("Critical package $criticalPkg leaked into OPTIONAL_HEAVY_STREAMING_PACKAGES", criticalPkg in optionalPackages)
            assertFalse("Critical package $criticalPkg leaked into allKnownRestorablePackages", criticalPkg in restorableWithStock)
            assertFalse(
                "Critical package $criticalPkg leaked into allKnownRestorablePackages even when passed in stockLaunchers",
                criticalPkg in restorableEvenWithInjectedCritical
            )
        }
    }

    @Test
    fun isSafeToDisableBlocksCriticalPackagesAndAllowsSafeDebloatEntries() {
        assertFalse(SonyDebloatCatalog.isSafeToDisable("com.kumandan.tv"))
        assertFalse(SonyDebloatCatalog.isSafeToDisable("  com.kumandan.tv  "))
        assertFalse(SonyDebloatCatalog.isSafeToDisable(""))
        assertFalse(SonyDebloatCatalog.isSafeToDisable("   "))

        for (criticalPkg in SonyDebloatCatalog.CRITICAL_PROTECTED_PACKAGES) {
            assertFalse("isSafeToDisable should return false for $criticalPkg", SonyDebloatCatalog.isSafeToDisable(criticalPkg))
        }

        for (entry in SonyDebloatCatalog.SAFE_DEBLOAT_ENTRIES) {
            assertTrue("isSafeToDisable should return true for ${entry.packageName}", SonyDebloatCatalog.isSafeToDisable(entry.packageName))
        }
        for (entry in SonyDebloatCatalog.PARTNER_KEY_ENTRIES) {
            assertTrue("isSafeToDisable should return true for ${entry.packageName}", SonyDebloatCatalog.isSafeToDisable(entry.packageName))
        }
        for (entry in SonyDebloatCatalog.OPTIONAL_HEAVY_STREAMING_PACKAGES) {
            assertTrue("isSafeToDisable should return true for ${entry.packageName}", SonyDebloatCatalog.isSafeToDisable(entry.packageName))
        }
    }
}
