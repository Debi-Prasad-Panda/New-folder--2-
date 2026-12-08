package com.luminatv.app.core.updater

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luminatv.app.core.network.NetworkModule
import java.io.File
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppUpdateManagerTest {

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var manager: AppUpdateManagerImpl

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        context = ApplicationProvider.getApplicationContext()
        manager = AppUpdateManagerImpl(
            context = context,
            okHttpClient = NetworkModule.provideOkHttpClient(),
            json = NetworkModule.provideJson(),
            currentVersionCode = 1,
            currentVersionName = "1.0.0"
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        File(context.cacheDir, "updates").deleteRecursively()
    }

    @Test
    fun checkForUpdate_customVersionJson_returnsAvailableWhenNewer() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "versionCode": 2,
                      "versionName": "1.1.0",
                      "apkUrl": "${server.url("/LuminaTV-1.1.0.apk")}",
                      "changelog": "Added glassmorphic UI and in-app updater",
                      "fileSizeBytes": 1024
                    }
                    """.trimIndent()
                )
        )

        val status = manager.checkForUpdate(server.url("/version.json").toString())

        assertTrue(status is UpdateStatus.Available)
        val info = (status as UpdateStatus.Available).info
        assertEquals(2, info.versionCode)
        assertEquals("1.1.0", info.versionName)
        assertEquals("Added glassmorphic UI and in-app updater", info.changelog)
        assertEquals(1024L, info.fileSizeBytes)
        assertEquals(status, manager.status.value)
    }

    @Test
    fun checkForUpdate_customVersionJson_returnsUpToDateWhenSameOrOlder() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "versionCode": 1,
                      "versionName": "1.0.0",
                      "apkUrl": "https://example.com/LuminaTV-1.0.0.apk"
                    }
                    """.trimIndent()
                )
        )

        val status = manager.checkForUpdate(server.url("/version.json").toString())
        assertEquals(UpdateStatus.UpToDate, status)
        assertEquals(UpdateStatus.UpToDate, manager.status.value)
    }

    @Test
    fun checkForUpdate_gitHubReleaseJson_picksApkAssetAndReturnsAvailable() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v1.2.0",
                      "name": "LuminaTV v1.2.0",
                      "body": "- Frosted glass refresh\n- Self-updater support",
                      "assets": [
                        {
                          "name": "LuminaTV-1.2.0.apk.sha256",
                          "browser_download_url": "https://example.com/LuminaTV-1.2.0.apk.sha256",
                          "size": 64
                        },
                        {
                          "name": "LuminaTV-1.2.0-release.apk",
                          "browser_download_url": "${server.url("/LuminaTV-1.2.0-release.apk")}",
                          "size": 204800
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val status = manager.checkForUpdate(server.url("/repos/owner/repo/releases/latest").toString())

        assertTrue(status is UpdateStatus.Available)
        val info = (status as UpdateStatus.Available).info
        assertEquals("1.2.0", info.versionName)
        assertEquals("v1.2.0", info.releaseTag)
        assertTrue(info.apkUrl.endsWith("/LuminaTV-1.2.0-release.apk"))
        assertEquals("- Frosted glass refresh\n- Self-updater support", info.changelog)
        assertEquals(204800L, info.fileSizeBytes)
    }

    @Test
    fun checkForUpdate_gitHubReleaseJson_returnsUpToDateWhenSameSemanticVersion() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v1.0.0",
                      "assets": [
                        {
                          "name": "LuminaTV-1.0.0.apk",
                          "browser_download_url": "https://example.com/LuminaTV-1.0.0.apk"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val status = manager.checkForUpdate(server.url("/releases/latest").toString())
        assertEquals(UpdateStatus.UpToDate, status)
    }

    @Test
    fun checkForUpdate_gitHubReleaseJson_supportsBuildCodeSuffix() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v1.0.0+2",
                      "assets": [
                        {
                          "name": "LuminaTV-1.0.0.apk",
                          "browser_download_url": "https://example.com/LuminaTV-1.0.0.apk"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val status = manager.checkForUpdate(server.url("/releases/latest").toString())
        assertTrue(status is UpdateStatus.Available)
        val info = (status as UpdateStatus.Available).info
        assertEquals(2, info.versionCode)
        assertEquals("1.0.0", info.versionName)
    }

    @Test
    fun checkForUpdate_gitHubReleaseWithoutApkAsset_returnsError() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v1.3.0",
                      "assets": [
                        {
                          "name": "source.zip",
                          "browser_download_url": "https://example.com/source.zip"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val status = manager.checkForUpdate(server.url("/releases/latest").toString())
        assertTrue(status is UpdateStatus.Error)
    }

    @Test
    fun checkForUpdate_httpError_returnsError() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))

        val status = manager.checkForUpdate(server.url("/missing").toString())
        assertTrue(status is UpdateStatus.Error)
        assertTrue((status as UpdateStatus.Error).message.contains("404"))
    }

    @Test
    fun versionComparison_handlesMultiSegmentAndPrereleaseVersions() {
        assertTrue(
            manager.isNewerVersion(
                remote = UpdateInfo(versionCode = 0, versionName = "1.0.1", apkUrl = "https://x/a.apk"),
                currentCode = 1,
                currentName = "1.0.0"
            )
        )
        assertTrue(
            manager.isNewerVersion(
                remote = UpdateInfo(versionCode = 0, versionName = "2.0.0-beta.1", apkUrl = "https://x/a.apk"),
                currentCode = 1,
                currentName = "1.9.9"
            )
        )
        assertFalse(
            manager.isNewerVersion(
                remote = UpdateInfo(versionCode = 0, versionName = "0.9.9", apkUrl = "https://x/a.apk"),
                currentCode = 1,
                currentName = "1.0.0"
            )
        )
    }

    @Test
    fun downloadUpdate_streamsApkToCacheDirUpdates() = runTest {
        val payload = ByteArray(16 * 1024) { (it % 127).toByte() }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        )

        val info = UpdateInfo(
            versionCode = 2,
            versionName = "1.1.0",
            apkUrl = server.url("/LuminaTV-1.1.0.apk").toString(),
            fileSizeBytes = payload.size.toLong()
        )

        val status = manager.downloadUpdate(info)

        assertTrue(status is UpdateStatus.ReadyToInstall)
        val ready = status as UpdateStatus.ReadyToInstall
        assertTrue(ready.apkFile.exists())
        assertEquals("luminatv-update.apk", ready.apkFile.name)
        assertEquals("updates", ready.apkFile.parentFile?.name)
        assertEquals(payload.size.toLong(), ready.apkFile.length())
    }
}
