package app.afinador

import java.util.Locale

/** Una nota sostenida ya cerrada: inicio y duración en ms, nota MIDI mostrada y cents medios. */
data class TranscribedNote(val startMs: Long, val midi: Int, val durationMs: Long, val avgCents: Float)

/**
 * Convierte la secuencia de lecturas del afinador (tiempo, nota o silencio) en notas sostenidas.
 * Pura: sin Android ni reloj propio; el llamador pasa el tiempo en ms (siempre creciente).
 *
 * - Mientras la nota no cambie, se acumula en una sola entrada.
 * - Un silencio o una nota distinta de menos de [MIN_NOTE_MS] no corta la nota en curso.
 * - Un silencio de más de [GAP_MS] la cierra; las notas de menos de [MIN_NOTE_MS] se descartan.
 */
class Transcriber(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {
    private class Run(val midi: Int, val start: Long, cents: Float) {
        var last = start
        private var centsSum = cents.toDouble()
        private var count = 1
        fun add(t: Long, cents: Float) { last = t; centsSum += cents; count++ }
        val duration get() = last - start
        fun avgCents() = (centsSum / count).toFloat()
    }

    private val done = ArrayDeque<TranscribedNote>()
    private var current: Run? = null
    private var candidate: Run? = null

    val entries: List<TranscribedNote> get() = done.toList()

    private fun open(t: Long, n: NoteInfo) = Run(n.midi, t, n.cents)

    /** Una lectura: [note] es null si no se oye nada. */
    fun feed(timeMs: Long, note: NoteInfo?) {
        val cur = current
        if (cur != null && timeMs - cur.last > GAP_MS) { closeCurrent(); candidate = null }
        if (candidate?.let { timeMs - it.last > GAP_MS } == true) candidate = null
        if (note == null) return
        val c = current
        when {
            c == null -> current = open(timeMs, note)
            note.midi == c.midi -> { c.add(timeMs, note.cents); candidate = null }
            else -> trackCandidate(timeMs, note)
        }
    }

    /** Una nota distinta solo sustituye a la actual si se mantiene al menos [MIN_NOTE_MS]. */
    private fun trackCandidate(t: Long, n: NoteInfo) {
        val cand = candidate?.takeIf { it.midi == n.midi }?.also { it.add(t, n.cents) } ?: open(t, n).also { candidate = it }
        if (cand.duration >= MIN_NOTE_MS) { closeCurrent(); current = cand; candidate = null }
    }

    /** Cierra la nota en curso (al parar o pausar); el texto acumulado se conserva. */
    fun finish() { closeCurrent(); candidate = null }

    private fun closeCurrent() {
        val r = current ?: return
        current = null
        if (r.duration < MIN_NOTE_MS) return
        done.addLast(TranscribedNote(r.start, r.midi, r.duration, r.avgCents()))
        while (done.size > maxEntries) done.removeFirst()
    }

    companion object {
        const val MIN_NOTE_MS = 150L
        const val GAP_MS = 250L
        const val DEFAULT_MAX_ENTRIES = 5000
    }
}

/** Texto legible de la transcripción: `mm:ss.d  Nota  d.d s  ±c cents`, con los decimales de [locale]. */
class TranscriptFormat(
    private val names: Array<String>,
    private val locale: Locale,
    private val secondsUnit: String,
    private val centsText: (Int) -> String,
) {
    private fun tenths(ms: Long) = Math.round(ms / 100.0)

    private fun stamp(ms: Long): String {
        val t = tenths(ms)
        return String.format(locale, "%02d:%02d%s%d", t / 600, t % 600 / 10, decimalSeparator(), t % 10)
    }

    private fun decimalSeparator() = java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator

    private fun duration(ms: Long): String {
        val t = tenths(ms)
        return "${t / 10}${decimalSeparator()}${t % 10} $secondsUnit"
    }

    fun line(e: TranscribedNote) =
        "${stamp(e.startMs)}  ${NoteInfo(e.midi, 0f).label(names)}  ${duration(e.durationMs)}  ${centsText(Math.round(e.avgCents))}"

    fun text(entries: List<TranscribedNote>) = entries.joinToString("\n") { line(it) }
}

/**
 * Transcripción en curso, fuera de la Activity para sobrevivir a rotaciones y pausas.
 * Solo se usa desde el hilo principal.
 */
object Transcription {
    var recording = false
        private set
    private var transcriber = Transcriber()

    val entries: List<TranscribedNote> get() = transcriber.entries

    private var originMs = 0L

    /** [nowMs]: reloj monótono; los tiempos de las líneas se cuentan desde aquí. */
    fun start(nowMs: Long) { transcriber = Transcriber(); originMs = nowMs; recording = true }

    fun stop() { transcriber.finish(); recording = false }

    fun feed(nowMs: Long, note: NoteInfo?) { if (recording) transcriber.feed(nowMs - originMs, note) }

    /** Al pausar la app: cierra la nota en curso pero sigue grabando el texto. */
    fun pause() { if (recording) transcriber.finish() }
}
