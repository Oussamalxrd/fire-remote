// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
