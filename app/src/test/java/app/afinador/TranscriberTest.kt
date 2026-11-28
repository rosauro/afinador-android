package app.afinador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TranscriberTest {
    private val la4 = NoteInfo(69, 2f)
    private val si4 = NoteInfo(71, -4f)
    private val names = arrayOf("Do", "Do♯", "Re", "Re♯", "Mi", "Fa", "Fa♯", "Sol", "Sol♯", "La", "La♯", "Si")

    /** Alimenta [note] cada [step] ms desde [from] hasta [to] (incluido). */
    private fun Transcriber.play(note: NoteInfo?, from: Long, to: Long, step: Long = 50) {
        var t = from
        while (t <= to) { feed(t, note); t += step }
    }

    private fun format(t: Transcriber, locale: Locale = Locale.US) =
        TranscriptFormat(names, locale, "s") { "%+d cents".format(it) }.text(t.entries)

    @Test fun notaSostenidaEsUnaSolaLineaConSuDuracion() {
        val t = Transcriber()
        t.play(la4, 3200, 5300)
        t.finish()
        assertEquals(listOf(TranscribedNote(3200, 69, 2100, 2f)), t.entries)
    }

    @Test fun cambioDeNotaCierraLaAnteriorYAbreOtra() {
        val t = Transcriber()
        t.play(la4, 0, 1000)
        t.play(si4, 1050, 2000)
        t.finish()
        assertEquals(listOf(69, 71), t.entries.map { it.midi })
        assertEquals(listOf(0L, 1050L), t.entries.map { it.startMs })
    }

    @Test fun titubeoCortoNoCortaLaNota() {
        val t = Transcriber()
        t.play(la4, 0, 1000)
        t.play(null, 1050, 1150)       // pausa breve
        t.play(la4, 1200, 2000)
        t.finish()
        assertEquals(1, t.entries.size)
        assertEquals(2000L, t.entries[0].durationMs)
    }

    @Test fun otraNotaMuyBrevePorMedioNoCortaLaNota() {
        val t = Transcriber()
        t.play(la4, 0, 1000)
        t.feed(1050, si4)               // una lectura suelta
        t.play(la4, 1100, 2000)
        t.finish()
        assertEquals(1, t.entries.size)
        assertEquals(69, t.entries[0].midi)
    }

    @Test fun notaMasCortaQueElUmbralSeDescarta() {
        val t = Transcriber()
        t.play(la4, 0, 100)             // 0,1 s
        t.finish()
        assertTrue(t.entries.isEmpty())
    }

    @Test fun silencioLargoCortaLaNotaYNoSeAnota() {
        val t = Transcriber()
        t.play(la4, 0, 1000)
        t.play(null, 1050, 3000)
        t.play(la4, 3050, 4000)
        t.finish()
        assertEquals(listOf(0L, 3050L), t.entries.map { it.startMs })
        assertEquals(listOf(1000L, 950L), t.entries.map { it.durationMs })
    }

    @Test fun finishCierraLaNotaEnCursoYNoPierdeTexto() {
        val t = Transcriber()
        t.play(la4, 0, 1000)
        assertTrue(t.entries.isEmpty())
        t.finish()
        assertEquals(1, t.entries.size)
        t.play(la4, 5000, 6000)         // tras pausar y volver
        t.finish()
        assertEquals(2, t.entries.size)
    }

    @Test fun centsEsLaMediaDeLaNota() {
        val t = Transcriber()
        t.play(NoteInfo(69, 10f), 0, 500)
        t.play(NoteInfo(69, -4f), 550, 1000)
        t.finish()
        assertEquals(3.0f, t.entries[0].avgCents, 1.5f)
    }

    @Test fun topeDeMemoriaDescartaLasMasAntiguas() {
        val t = Transcriber(maxEntries = 3)
        for (i in 0 until 5) { t.play(la4, i * 2000L, i * 2000L + 500); t.play(null, i * 2000L + 550, i * 2000L + 1500) }
        t.finish()
        assertEquals(listOf(4000L, 6000L, 8000L), t.entries.map { it.startMs })
    }

    @Test fun formatoDeLinea() {
        val t = Transcriber()
        t.play(la4, 3200, 5300)
        t.finish()
        assertEquals("00:03.2  La4  2.1 s  +2 cents", format(t))
    }

    @Test fun formatoUsaLaConfiguracionRegional() {
        val t = Transcriber()
        t.play(la4, 3200, 5300)
        t.finish()
        assertEquals("00:03,2  La4  2,1 s  +2 cents", format(t, Locale("es")))
    }

    @Test fun formatoConMinutosYVariasLineas() {
        val t = Transcriber()
        t.play(si4, 61_000, 62_000)
        t.play(la4, 62_050, 63_000)
        t.finish()
        assertEquals(listOf("01:01.0  Si4  1.0 s  -4 cents", "01:02.1  La4  1.0 s  +2 cents"), format(t).lines())
    }
}
