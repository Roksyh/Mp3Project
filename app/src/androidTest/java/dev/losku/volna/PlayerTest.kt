package dev.losku.volna

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.content.ContentValues
import android.provider.MediaStore
import android.os.SystemClock
import androidx.test.ext.junit.rules.ActivityScenarioRule
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class PlayerTest {
    companion object {
        @JvmStatic @org.junit.BeforeClass fun allowAudioInTestPackage() {
            val inst = InstrumentationRegistry.getInstrumentation()
            inst.uiAutomation.grantRuntimePermission(inst.targetContext.packageName,audioPermission)
        }
    }
    @get:Rule val rule = ActivityScenarioRule(MainActivity::class.java)
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for player" }
            SystemClock.sleep(120)
        }
    }

    private fun findLabel(label: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.text?.toString()==label || node.contentDescription?.toString()==label) return node
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                find(child)?.let { return it }
            }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
    }

    private fun click(label: String) {
        await {
            var node = findLabel(label)
            while (node != null && !node.isClickable) node = node.parent
            node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        SystemClock.sleep(600)
    }

    @Test fun interfaceColors() {
        val app = instrumentation.targetContext.applicationContext as Volna
        lateinit var vm: PlayerModel
        rule.scenario.onActivity { vm = ViewModelProvider(it)[PlayerModel::class.java] }
        await { !vm.loading && !vm.scanning }
        val original = vm.uiHue
        val walls = vm.wallpapers
        try {
            click("Настройки")
            click("Цвет интерфейса")
            click("Океан")
            await { vm.uiHue == 215 && app.prefs.getInt("ui_hue", SUNSET) == 215 }
            capture("colors")
            click("Готово")
            await { vm.sheet.isEmpty() }
            capture("ocean")
            click("Настройки")
            click("Цвет интерфейса")
            click("Графит")
            await { vm.uiHue == GRAPHITE }
            tapSlider("Оттенок интерфейса")
            await { vm.uiHue in 177..183 }
            val chosen = vm.uiHue
            click("К настройкам")
            await { app.prefs.getInt("ui_hue", SUNSET) == chosen }
            click("Цвет интерфейса")
            click("Сбросить")
            await { vm.uiHue == SUNSET }
            assertEquals(walls, vm.wallpapers)
            click("Готово")
        } finally {
            main { vm.uiHue = original; vm.saveHue() }
        }
    }

    private fun tapSlider(label: String) {
        val bounds = android.graphics.Rect()
        fun locate(node: AccessibilityNodeInfo): Boolean {
            if (node.rangeInfo != null || node.contentDescription?.contains(label) == true) {
                node.getBoundsInScreen(bounds)
                return true
            }
            return (0 until node.childCount).any { node.getChild(it)?.let(::locate) == true }
        }
        await { instrumentation.uiAutomation.rootInActiveWindow?.let(::locate) == true }
        val down = SystemClock.uptimeMillis()
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
    }

    @Test fun importAndRecognitionMenusCoexist() {
        lateinit var vm: PlayerModel
        rule.scenario.onActivity { vm = ViewModelProvider(it)[PlayerModel::class.java] }
        await { !vm.loading && !vm.scanning }
        main { vm.tab = 0; vm.full = false }
        val hasSongs = main { vm.library.entries.any { it.category == 0 } }
        click(if (hasSongs) "Добавить" else "Добавить аудио")
        val before = main { vm.scanVersion }
        click("Обновить список MP3")
        await { vm.scanVersion > before && !vm.scanning }
        click("Импорт из Spotify")
        await { vm.sheet == "spotify" }
        click("Отмена")
        await { vm.sheet.isEmpty() }
        assertTrue(main { vm.importing.isEmpty() })
        click("Настройки")
        click("Узнать трек")
        // The preparation button only appears if the device has songs.
        await { vm.sheet == "recognize" && findLabel("Удалить базу и модель") != null }
    }

    @Test fun autoDiscoveryAndShuffle() {
        val app = instrumentation.targetContext.applicationContext as Volna
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 29 && app.canReadAudio())
        lateinit var vm: PlayerModel
        rule.scenario.onActivity { vm = ViewModelProvider(it)[PlayerModel::class.java] }
        await { !vm.loading && !vm.scanning && vm.player!=null }
        val resolver=app.contentResolver
        val values=ContentValues().apply {
            put("_display_name","Volna Search ${System.nanoTime()}.MP3")
            put("mime_type","audio/mpeg")
            put("relative_path","Music/VolnaTest/")
            put("is_pending",1)
        }
        val uri=checkNotNull(resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,values))
        val id="device-"+uri.lastPathSegment
        var deleted=false
        try {
            val frame=ByteArray(417)
            frame[0]=0xff.toByte(); frame[1]=0xfb.toByte(); frame[2]=0x90.toByte()
            checkNotNull(resolver.openOutputStream(uri)).buffered().use { out ->
                repeat(2400) { out.write(frame) }
            }
            resolver.update(uri,ContentValues().apply { put("is_pending",0) },null,null)
            // No manual refresh. The ContentObserver must notice this file.
            await { id in vm.library.byId }
            val song=vm.library.byId.getValue(id)
            assertEquals(0,song.category)
            assertTrue(song.automatic)
            main { vm.openEditor(song.copy(title="Найдено автоматически")); vm.commit() }
            await { vm.library.byId[id]?.title=="Найдено автоматически" }
            capture("discovery")
            main { vm.play(listOf(vm.library.byId.getValue(id)),0) }
            await { main { vm.player!!.isPlaying } }
            main { vm.toggle() }
            await { !vm.playing }
            click("Вперемешку")
            await { vm.shuffle }
            capture("shuffle")
            main { vm.toggleAnimations() }
            click("Вперемешку")
            await { !vm.shuffle }
            main { vm.toggleAnimations(); vm.full=false }
            rule.scenario.moveToState(Lifecycle.State.CREATED)
            rule.scenario.moveToState(Lifecycle.State.RESUMED)
            await { !vm.scanning }
            assertEquals(1,vm.library.entries.count { it.id==id })
            assertEquals("Найдено автоматически",vm.library.byId[id]?.title)
            assertEquals(1,resolver.delete(uri,null,null))
            deleted=true
            await { id !in vm.library.byId }
        } finally {
            main { vm.player?.clearMediaItems() }
            if (!deleted) resolver.delete(uri,null,null)
            app.db.writableDatabase.delete("entries","id=?",arrayOf(id))
        }
    }

    private fun capture(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(850)
        val inst = InstrumentationRegistry.getInstrumentation()
        val root = inst.uiAutomation.rootInActiveWindow
        if (root?.packageName == "android" && root.findAccessibilityNodeInfosByText("System UI").isNotEmpty()) {
            click("Wait")
            SystemClock.sleep(1200)
        }
        val image = inst.uiAutomation.takeScreenshot()
        val file = File(inst.targetContext.getExternalFilesDir(null), "$name.png")
        file.outputStream().use { Bitmap.createScaledBitmap(image,image.width/2,image.height/2,true)
            .compress(Bitmap.CompressFormat.PNG,100,it) }
    }

    @Test fun audioAndPlaylists() {
        val app = instrumentation.targetContext.applicationContext as Volna
        lateinit var vm: PlayerModel
        rule.scenario.onActivity { vm = ViewModelProvider(it)[PlayerModel::class.java] }
        await { !vm.loading && vm.player!=null }
        capture("home")
        // A silent MPEG-1 Layer III fixture, 128 kbit/s at 44.1 kHz.
        val file = File(app.cacheDir,"test.mp3")
        val frame = ByteArray(417)
        frame[0]=0xff.toByte()
        frame[1]=0xfb.toByte()
        frame[2]=0x90.toByte()
        file.outputStream().buffered().use { out -> repeat(7200) {out.write(frame)} }
        val song = Entry(id="fixture-a",uri=Uri.fromFile(file).toString(),category=0,title="Солнечный ветер",
            artist="Волна",duration=188000)
        val list = Entry(id="fixture-list",title="Дорога")
        try {
            main { vm.openEditor(song); vm.commit() }
            await { song.id in vm.library.byId }
            main { vm.openEditor(list); vm.commit() }
            await { list.id in vm.library.byId }
            main { vm.member(list.id,song.id,true) }
            await { vm.library.tracks(list.id).size==1 }
            assertEquals(song,app.db.read().tracks(list.id).single())
            capture("library")
            main { vm.play(vm.library.tracks(list.id),0,list.id) }
            assertEquals(list.id,vm.playingListId)
            await { main { vm.player?.isPlaying==true } }
            main { vm.adjustSpeed(2f); vm.skip(30); vm.adjustTone(Tone(true,profiles.getValue("Бас"))) }
            await { main { vm.player!!.currentPosition>=30000L && vm.speed==2f } }
            capture("player")
            rule.scenario.moveToState(Lifecycle.State.CREATED)
            // AudioTrack can briefly underrun when the emulator backgrounds the activity.
            // Require a full sample at the original rate threshold after it recovers.
            val samples = mutableListOf<Long>()
            val advanced = (1..3).any {
                val start = main { vm.player!!.currentPosition }
                SystemClock.sleep(1600)
                val delta = main {
                    val player = vm.player!!
                    assertEquals(2f, player.playbackParameters.speed, 0.001f)
                    player.currentPosition - start
                }
                samples.add(delta)
                delta > 2000L
            }
            assertTrue("Background playback at 2x, advances per 1600 ms: $samples", advanced)
            rule.scenario.moveToState(Lifecycle.State.RESUMED)
            main { vm.toggle() }
            await { !vm.playing }
            tapSlider("Позиция трека")
            await { main { vm.player!!.currentPosition in 90000L..98000L } }
            main { vm.sheet="eq"; vm.adjustTone(Tone(true,profiles.getValue("Голос"))) }
            assertEquals(profiles.getValue("Голос"),vm.tone.gains)
            capture("equalizer")
            main { vm.sheet=""; vm.member(list.id,song.id,false) }
            await { vm.library.tracks(list.id).isEmpty() }
            rule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            await { app.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
            SystemClock.sleep(1200)
            capture("landscape")
            rule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            await { app.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
            assertEquals(song.id,vm.currentId)
        } finally {
            main {
                vm.player?.clearMediaItems()
                vm.adjustSpeed(1f)
                vm.adjustTone(Tone())
            }
            app.db.remove(song)
            app.db.remove(list)
            file.delete()
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun emptyAudioBuffer() {
        val processor = ToneProcessor(instrumentation.targetContext.applicationContext as Volna)
        processor.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(
            44100, 2, androidx.media3.common.C.ENCODING_PCM_16BIT))
        processor.flush()
        processor.queueInput(androidx.media3.common.audio.AudioProcessor.EMPTY_BUFFER)
        assertFalse(processor.output.hasRemaining())
    }

    @Test fun images() {
        val app = instrumentation.targetContext.applicationContext as Volna
        val header = "47494638396101000100800000000000ffffff"
        val frame = "21f904000a0000002c0000000001000100000202"
        val gif = (header+frame+"440100"+frame+"4c01003b").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val file = File(app.picture(gif.inputStream()))
        try {
            assertTrue(ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) is AnimatedImageDrawable)
        } finally { file.delete() }
        val tooLarge = runCatching { app.picture(ByteArray(12*1024*1024+1).inputStream()) }
        assertTrue(tooLarge.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { app.picture("bad".byteInputStream()) }.isFailure)
    }
}
