// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.content.pm.PackageManager.GET_SIGNATURES
import android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class UpdaterTest {
    @Test fun versions() {
        assertTrue(Updater.newer("1.10", "1.9"))
        assertTrue(Updater.newer("1.7.1", "1.7"))
        assertFalse(Updater.newer("1.7", "1.7.0"))
        assertFalse(Updater.newer("1.6", "1.7"))
    }

    @Test fun picksNewestPhoneApk() {
        val json = """[
          {"draft":false,"prerelease":false,"assets":[
            {"name":"FireRemote.exe","browser_download_url":"https://github.com/x/FireRemote.exe"},
            {"name":"FireRemote-Phone-1.7.apk","browser_download_url":"https://github.com/x/FireRemote-Phone-1.7.apk"}]},
          {"draft":false,"prerelease":true,"assets":[
            {"name":"FireRemote-Phone-1.9.apk","browser_download_url":"https://github.com/x/beta.apk"}]},
          {"draft":true,"prerelease":false,"assets":[
            {"name":"FireRemote-Phone-2.0.apk","browser_download_url":"https://github.com/x/draft.apk"}]},
          {"draft":false,"prerelease":false,"assets":[
            {"name":"FireRemote-Phone-1.10.apk","browser_download_url":"https://github.com/x/FireRemote-Phone-1.10.apk"},
            {"name":"FireRemote-Phone-1.8.apk.sig","browser_download_url":"https://github.com/x/sig"}]}
        ]"""
        assertEquals("1.10" to "https://github.com/x/FireRemote-Phone-1.10.apk", Updater.newest(json))
        assertNull(Updater.newest("[]"))
    }

    // The signature of a downloaded file, Android 8 to 16.

    /** early13: the first Android 13, before it was mended late in 2022. */
    private class Android(val name: String, val sdk: Int, val early13: Boolean = false)

    private val androids = listOf(
        Android("8.0", 26), Android("8.1", 27), Android("9", 28), Android("10", 29), Android("11", 30), Android("12", 31),
        Android("12L", 32), Android("13, early", 33, early13 = true), Android("13", 33), Android("14", 34), Android("15", 35), Android("16", 36),
    )

    private val installed = Updater.Signed("app.fireremote.phone", 10, setOf("ours"))

    /**
     * What getPackageArchiveInfo gives for a file signed with [key] (null: Android can't read it).
     * Android 9, 10 and the first 13 look for a signature only if GET_SIGNATURES is asked for. From Android 9 on
     * the app reads it from signingInfo, which is only filled if GET_SIGNING_CERTIFICATES is asked for.
     */
    private fun file(a: Android, flags: Int, key: String?, name: String = installed.packageName, code: Long = 11): Updater.Signed {
        val onlyOld = a.sdk <= 29 || a.early13
        val reads = flags and (if (onlyOld) GET_SIGNATURES else GET_SIGNATURES or GET_SIGNING_CERTIFICATES) != 0
        val filled = a.sdk < 28 || flags and GET_SIGNING_CERTIFICATES != 0
        return Updater.Signed(name, code, if (key != null && reads && filled) setOf(key) else emptySet())
    }

    @Test fun asksForTheSignatureAsEachAndroidNeedsIt() {
        for (a in androids) {
            val flags = Updater.fileFlags(a.sdk)
            assertEquals(a.name, if (a.sdk < 28) GET_SIGNATURES else GET_SIGNATURES or GET_SIGNING_CERTIFICATES, flags)
            assertEquals(a.name, setOf("ours"), file(a, flags, "ours").signers)
        }
        // What 1.8 asked for, and why it refused every update on these.
        val blind = androids.filter { it.sdk >= 28 && file(it, GET_SIGNING_CERTIFICATES, "ours").signers.isEmpty() }
        assertEquals(listOf("9", "10", "13, early"), blind.map { it.name })
    }

    @Test fun takesOurKey() {
        for (a in androids) assertTrue(a.name, Updater.genuine(file(a, Updater.fileFlags(a.sdk), "ours"), installed))
    }

    @Test fun refusesAnotherKey() {
        for (a in androids) assertFalse(a.name, Updater.genuine(file(a, Updater.fileFlags(a.sdk), "another"), installed))
        assertFalse(Updater.genuine(Updater.Signed(installed.packageName, 11, setOf("ours", "another")), installed))
    }

    @Test fun withoutASignatureAndroidDecides() {
        for (a in androids) assertTrue(a.name, Updater.genuine(file(a, Updater.fileFlags(a.sdk), null), installed))
    }

    @Test fun refusesAnotherAppAndOldVersions() {
        for (a in androids) for (key in listOf("ours", null)) {
            val flags = Updater.fileFlags(a.sdk)
            assertFalse(a.name, Updater.genuine(file(a, flags, key, name = "app.another"), installed))
            assertFalse(a.name, Updater.genuine(file(a, flags, key, code = 10), installed))
            assertFalse(a.name, Updater.genuine(file(a, flags, key, code = 9), installed))
        }
        assertFalse("not an APK", Updater.genuine(null, installed))
    }
}
