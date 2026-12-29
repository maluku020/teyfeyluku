import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.maluku.luku.App
import com.maluku.luku.LukuWindow
import com.maluku.luku.data.AppDirs
import com.maluku.luku.data.PlayInfo
import com.maluku.luku.data.StreamItem
import com.maluku.luku.ui.*
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.AWTEvent
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Robot
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.io.File
import javax.swing.JFrame
import javax.swing.SwingUtilities

/**
 * Proef op een echte Mac met een echt beeldscherm: het echte venster, de echte speler, echte muisklikken en toetsen.
 * Draait alleen op de Mac (workflow mac-venster.yml). De proeffilm is helemaal groen, met 2 geluidssporen en 2 ondertitels.
 */
class MacVensterTest {
    private val app get() = App.instance
    private val robot = Robot().apply { autoDelay = 40 }
    private val fout = ArrayList<String>()
    private var nr = 0
    private var speelt by mutableStateOf(false)
    private val foto = File(System.getProperty("luku.foto")).apply { mkdirs() }

    private fun <T> scherm(f: () -> T): T { var r: Result<T>? = null; SwingUtilities.invokeAndWait { r = runCatching(f) }; return r!!.getOrThrow() }
    private val w get() = WindowCtl.window as JFrame

    private fun knopen(): List<SemanticsNode> = scherm {
        val o = listOf(eigenaar ?: zoekEigenaar(w).also { eigenaar = it })
        val uit = ArrayList<SemanticsNode>()
        fun loop(n: SemanticsNode) { uit += n; n.children.forEach(::loop) }
        o.forEach { loop(it.rootSemanticsNode) }; uit
    }
    /** Compose geeft de knoppen van een echt venster niet zomaar; we zoeken ze op binnen het venster zelf. */
    private var eigenaar: SemanticsOwner? = null
    private fun zoekEigenaar(begin: Any): SemanticsOwner {
        val gezien = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>()); val rij = ArrayDeque<Any>(); rij += begin
        while (rij.isNotEmpty() && gezien.size < 60_000) {
            val x = rij.removeFirst(); if (!gezien.add(x)) continue
            if (x is SemanticsOwner) return x
            if (x is Collection<*>) { x.forEach { if (it != null) rij += it }; continue }
            if (x is Map<*, *>) { (x.keys + x.values).forEach { if (it != null) rij += it }; continue }
            var c: Class<*>? = x.javaClass
            if (!c!!.name.startsWith("androidx.compose.ui") && !c.name.startsWith("kotlin.")) continue
            while (c != null && (c.name.startsWith("androidx.compose.ui") || c.name.startsWith("kotlin."))) {
                for (v in c.declaredFields) if (!v.type.isPrimitive && !java.lang.reflect.Modifier.isStatic(v.modifiers)) runCatching { v.isAccessible = true; v.get(x)?.let { rij += it } }
                c = c.superclass
            }
        }
        error("knoppen niet te vinden (${gezien.size} dingen bekeken)")
    }
    private fun naam(n: SemanticsNode) = (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
    private fun knoop(t: String) = knopen().lastOrNull { n -> naam(n).any { it == t || (t.endsWith("*") && t.dropLast(1) in it) } }

    private fun maak(n: String) { ProcessBuilder("screencapture", "-x", File(foto, "%02d-%s.png".format(nr++, n)).path).inheritIO().start().waitFor() }
    private fun beeld() = robot.createScreenCapture(Rectangle(Toolkit.getDefaultToolkit().screenSize))
    private fun tot(sec: Int, f: () -> Boolean): Boolean { val e = System.currentTimeMillis() + sec * 1000; while (System.currentTimeMillis() < e) { if (runCatching(f).getOrDefault(false)) return true; Thread.sleep(150) }; return false }
    private fun proef(wat: String, goed: Boolean, extra: Any? = null) { println((if (goed) "  GOED  " else "  FOUT  ") + wat + (extra?.let { " ($it)" } ?: "")); maak((if (goed) "goed-" else "FOUT-") + wat.filter { it.isLetterOrDigit() || it == ' ' }.replace(' ', '-').take(50)); if (!goed) fout += wat }

    private fun beweeg() { val b = w.bounds; robot.mouseMove(b.x + b.width / 3, b.y + b.height / 3); robot.mouseMove(b.x + b.width / 3 + 25, b.y + b.height / 3 + 25); Thread.sleep(400) }
    /** Klikken op de plek waar de knop volgens het scherm hoort te staan. */
    private fun klik(t: String): Boolean {
        beweeg()
        if (!tot(6) { knoop(t) != null }) { println("     knop niet gevonden: $t. Wel: ${knopen().flatMap(::naam).take(40)}"); return false }
        val r = knoop(t)!!.boundsInWindow
        val p = scherm { w.contentPane.locationOnScreen }; val s = w.graphicsConfiguration.defaultTransform.scaleX
        val x = (p.x + r.center.x / s).toInt(); val y = (p.y + r.center.y / s).toInt()
        println("     klik '$t' op $x,$y")
        robot.mouseMove(x - 3, y); robot.mouseMove(x, y); Thread.sleep(150); robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); Thread.sleep(60); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); Thread.sleep(500)
        return true
    }
    private fun toets(k: Int) { robot.keyPress(k); Thread.sleep(50); robot.keyRelease(k); Thread.sleep(500) }

    /** Overal onze groene film tot aan de rand? Dan ligt er geen menubalk of Dock overheen. */
    private fun randVrij(): String? {
        val b = beeld(); val mis = ArrayList<String>()
        for ((n, y) in listOf("boven" to 2, "onder" to b.height - 4, "Dock" to b.height - 34)) for (i in 1..40) {
            val c = java.awt.Color(b.getRGB(b.width * i / 41, y))
            if (n == "Dock" && (c.red > 60 && c.green > 60 && c.blue > 60 && c.red - c.blue in -25..25)) continue // wit van onze eigen knoppen
            if (c.red > 45 || c.blue > 45) // groen = film, zwart = rand van de film; iets anders is niet van ons
                mis += "$n x=${b.width * i / 41} rgb=${c.red},${c.green},${c.blue}"
        }
        return if (mis.size > 2) "${mis.size} plekken, bijv. " + mis.take(3) else null
    }
    private fun stand(n: String) = println("  -- $n: venster ${w.bounds}, inhoud op ${scherm { w.contentPane.locationOnScreen }}, scherm ${w.graphicsConfiguration.bounds}, randen ${Toolkit.getDefaultToolkit().getScreenInsets(w.graphicsConfiguration)}, vol=${WindowCtl.isFullscreen}, actief=${w.isActive}, focus=${w.focusOwner?.javaClass?.simpleName}")

    @Test fun spelerOpDeMac() {
        assumeTrue("alleen op de Mac", AppDirs.isMac && System.getenv("MACPROEF") != null)
        assertTrue("VLC werkt niet", app.vlc.available && !app.vlc.external)
        Toolkit.getDefaultToolkit().addAWTEventListener({ e ->
            if (e.id == MouseEvent.MOUSE_PRESSED || e.id == MouseEvent.MOUSE_RELEASED) (e as MouseEvent).let { println("       muis ${if (e.id == MouseEvent.MOUSE_PRESSED) "neer" else "op"} ${it.x},${it.y} scherm ${it.xOnScreen},${it.yOnScreen} op ${it.component.javaClass.simpleName}") }
            if (e.id == KeyEvent.KEY_PRESSED) println("       toets ${KeyEvent.getKeyText((e as KeyEvent).keyCode)}")
        }, AWTEvent.MOUSE_EVENT_MASK or AWTEvent.KEY_EVENT_MASK)
        val film = File(System.getenv("MACPROEF"))
        val stream = StreamItem("Proef", "1080p", "Proef", film.toURI().toString().replaceFirst("file:/", "file:///").replaceFirst("file://////", "file:///"), null, null, emptyList(), film.name)
        val info = PlayInfo("movie", "tt1", "tt1", "Proeffilm", null, "Proeffilm")
        val nav = Nav(Screen.Main())
        Thread {
            application(exitProcessOnExit = false) {
                LukuWindow(rememberWindowState(width = 1320.dp, height = 820.dp), ::exitApplication) {
                    if (speelt && nav.current is Screen.Player) PlayerScreen(nav, stream, info) else Text("Gewoon scherm")
                }
            }
        }.start()
        assertTrue("venster komt niet", tot(40) { w.isShowing }); Thread.sleep(2500); scherm { w.toFront(); w.requestFocus() }; Thread.sleep(500)
        stand("start"); maak("start"); val eerst = w.bounds
        scherm { nav.go(Screen.Player(stream, info)); speelt = true }
        proef("film speelt", tot(30) { app.vlc.playing && app.vlc.position() > 500 }); Thread.sleep(2500); stand("speler")

        beweeg(); val r = randVrij(); proef("hele scherm zonder menubalk en Dock", r == null, r)
        klik("Pauze"); proef("klik op pauze", tot(4) { !app.vlc.playing }); if (!app.vlc.playing) { klik("Pauze"); proef("klik op play", tot(4) { app.vlc.playing }) }
        for ((knop, spoor) in listOf("Ondertitels" to { app.vlc.subtitleTrack() }, "Geluid" to { app.vlc.audioTrack() })) {
            val oud = spoor(); klik(knop); val open = tot(4) { knoop("Sluiten") != null }; proef("klik op $knop opent het paneel", open)
            if (open) { Thread.sleep(500); val keuzes = knopen().flatMap(::naam).filter { "Track" in it || "Spoor" in it || "Proef" in it }.distinct(); println("     keuzes: $keuzes"); klik("ProefB*"); proef("$knop: ander spoor kiezen", tot(4) { spoor() != oud }, "$oud -> ${spoor()}"); klik("Sluiten"); proef("$knop: paneel dicht", tot(4) { knoop("Sluiten") == null }) }
        }
        toets(KeyEvent.VK_F); proef("F = uit volledig scherm", tot(6) { !WindowCtl.isFullscreen && w.bounds.height < w.graphicsConfiguration.bounds.height - 20 }, w.bounds); Thread.sleep(1200); stand("klein")
        klik("Pauze"); proef("klik op pauze in klein venster", tot(4) { !app.vlc.playing }); toets(KeyEvent.VK_SPACE); proef("spatie = play", tot(4) { app.vlc.playing })
        toets(KeyEvent.VK_F); Thread.sleep(1800); beweeg(); val r2 = randVrij(); proef("F = weer volledig scherm", WindowCtl.isFullscreen && r2 == null, r2); stand("weer vol")
        klik("Volledig scherm"); proef("knop volledig scherm uit", tot(6) { !WindowCtl.isFullscreen && w.bounds.height < w.graphicsConfiguration.bounds.height - 20 }, w.bounds); Thread.sleep(1200)
        klik("Volledig scherm"); proef("knop volledig scherm aan", tot(6) { WindowCtl.isFullscreen }); Thread.sleep(1800)
        klik("Terug"); proef("Terug gaat naar het gewone scherm", tot(6) { knoop("Gewoon scherm") != null }); Thread.sleep(1800); stand("na terug")
        val n = w.bounds; proef("venster weer zoals eerst", kotlin.math.abs(n.width - eerst.width) < 4 && kotlin.math.abs(n.height - eerst.height) < 4 && kotlin.math.abs(n.y - eerst.y) < 4, "$eerst -> $n")
        // Snel uit, in en weer uit: macOS is dan nog aan het schuiven en negeert opdrachten
        for (pauze in listOf(150L, 500L, 900L)) {
            scherm { nav.go(Screen.Player(stream, info)) }; tot(8) { WindowCtl.isFullscreen }; Thread.sleep(2500)
            scherm { nav.back() }; Thread.sleep(pauze); scherm { nav.go(Screen.Player(stream, info)) }; Thread.sleep(pauze); scherm { nav.back() }
            Thread.sleep(9000); stand("snel $pauze"); proef("snel uit in uit ($pauze ms): gewoon venster", !WindowCtl.isFullscreen && w.bounds.height < w.graphicsConfiguration.bounds.height - 20, w.bounds)
        }
        // Gemaximaliseerd venster: na de speler (weg met Esc) weer gemaximaliseerd
        scherm { WindowCtl.state!!.placement = androidx.compose.ui.window.WindowPlacement.Maximized }; Thread.sleep(2500); val groot = w.bounds; stand("maximaal")
        scherm { nav.go(Screen.Player(stream, info)) }; proef("maximaal: speler wordt volledig scherm", tot(8) { WindowCtl.isFullscreen }); Thread.sleep(3000)
        toets(KeyEvent.VK_ESCAPE); proef("Esc gaat terug", tot(6) { knoop("Gewoon scherm") != null }); Thread.sleep(6000); val na = w.bounds; stand("na maximaal")
        proef("maximaal blijft maximaal", kotlin.math.abs(na.width - groot.width) < 6 && kotlin.math.abs(na.height - groot.height) < 6, "$groot -> $na")
        println("MACPROEF: " + if (fout.isEmpty()) "ALLES GOED" else "FOUT: $fout")
        assertTrue(fout.toString(), fout.isEmpty())
    }
}
