package com.androidexplorer

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.ThemeMode
import com.androidexplorer.fs.ArchiveFormat
import com.androidexplorer.fs.ArchiveUtil
import com.androidexplorer.ui.Location
import com.androidexplorer.ui.MainViewModel
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowStatFs
import java.io.File

/** Zažene pravo aktivnost, klika po njej in zaslone izriše v PNG (build/screenshots). */
@OptIn(ExperimentalTestApi::class, ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi", shadows = [UiTest.StorageAccessShadow::class])
abstract class UiTest {
    @get:Rule val compose = createEmptyComposeRule()
    protected val root = Environment.getExternalStorageDirectory()
    protected lateinit var scenario: ActivityScenario<MainActivity>
    protected lateinit var vm: MainViewModel

    private fun picture(f: File, from: Int, to: Int) {
        val b = Bitmap.createBitmap(480, 360, Bitmap.Config.ARGB_8888)
        Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 480f, 360f, from, to, Shader.TileMode.CLAMP) })
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    protected fun sampleFiles() {
        listOf("DCIM/Kamera", "Download", "Documents", "Music", "Projekti/Prazna mapa").forEach { File(root, it).mkdirs() }
        picture(File(root, "DCIM/Kamera/IMG_2041.jpg"), 0xFF2F80ED.toInt(), 0xFF6FCF97.toInt())
        picture(File(root, "DCIM/Kamera/IMG_2042.jpg"), 0xFFEB5757.toInt(), 0xFFF2C94C.toInt())
        picture(File(root, "Download/zahod.jpg"), 0xFF9B51E0.toInt(), 0xFFF2994A.toInt())
        // Dovolj velika, da jo iskanje dvojnikov upošteva.
        File(root, "Download/zahod.jpg").appendBytes(ByteArray(2_400_000) { (it % 113).toByte() })
        File(root, "Download/zahod.jpg").copyTo(File(root, "Documents/zahod (1).jpg"))
        File(root, "Documents/porocilo.pdf").writeBytes(ByteArray(240_000))
        File(root, "Documents/zapiski.txt").writeText("Nakupovalni seznam\n\n- kruh\n- mleko\n- čaj\n")
        File(root, "Documents/tabela.xlsx").writeBytes(ByteArray(54_000))
        File(root, "Download/pesem.mp3").writeBytes(ByteArray(4_100_000))
        File(root, "Download/posnetek.mp4").writeBytes(ByteArray(9_300_000))
        File(root, "Projekti/main.kt").writeText("fun main() {}")
        ArchiveUtil.create(listOf(File(root, "Documents"), File(root, "DCIM")), File(root, "Download/varnostna kopija.zip"), ArchiveFormat.ZIP)
        ShadowContentResolver.registerProviderInternal("media", FakeMedia(root))
    }

    protected fun launch(settings: (AppSettings) -> AppSettings = { it }) {
        sampleFiles()
        // Barve so fiksne, zato tema ne sme slediti sistemu.
        ApplicationProvider.getApplicationContext<ExplorerApp>().settings.update { settings(it.copy(theme = ThemeMode.LIGHT, updateMode = com.androidexplorer.data.UpdateMode.OFF)) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { vm = ViewModelProvider(it)[MainViewModel::class.java] }
        settle()
    }

    @After fun close() { if (::scenario.isInitialized) scenario.close() }

    protected fun settle() {
        repeat(6) { ShadowLooper.idleMainLooper(); Thread.sleep(80); compose.waitForIdle() }
    }

    protected fun shot(name: String) { settle(); captureScreenRoboImage("build/screenshots/$name.png") }
    protected fun open(path: String) { vm.open(Location("local", if (path.isEmpty()) root.path else File(root, path).path)); settle() }
    protected fun tap(text: String) { compose.onNodeWithText(text).performClick(); settle() }
    protected fun tapIcon(label: String) { compose.onNodeWithContentDescription(label).performClick(); settle() }
    protected fun hold(text: String) { compose.onNodeWithText(text).performTouchInput { longClick() }; settle() }

    @Before fun reset() {
        allowStorage(true)
        // Tovarna si statično zapomni prvo aplikacijo, vsak test pa dobi svojo.
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        ShadowStatFs.registerStats(root, 31_000_000, 9_400_000, 9_400_000)
    }

    protected fun allowStorage(ok: Boolean) { StorageAccessShadow.allowed = ok }

    /** Robolectric dovoljenja za vse datoteke ne pozna. */
    @Implements(Environment::class)
    class StorageAccessShadow : ShadowEnvironment() {
        companion object {
            @JvmField var allowed = true
            @JvmStatic @Implementation(minSdk = 30) fun isExternalStorageManager(): Boolean = allowed
        }
    }

    /** Najmanjši nadomestek sistemske zbirke medijev. */
    private class FakeMedia(private val root: File) : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, sel: String?, args: Array<String>?, sort: String?): Cursor {
            val cols = projection ?: arrayOf(MediaStore.Files.FileColumns.DATA)
            val c = MatrixCursor(cols)
            root.walkTopDown().filter { it.isFile }.forEach { f ->
                val type = when (f.extension) { "jpg" -> 1; "mp3" -> 2; "mp4" -> 3; else -> 0 }
                if (sel?.contains("!=0") == true && type == 0) return@forEach
                c.addRow(cols.map { when (it) { "_data" -> f.path; "_size" -> f.length() * 1000; "media_type" -> type; else -> null } })
            }
            return c
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, v: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }
}
