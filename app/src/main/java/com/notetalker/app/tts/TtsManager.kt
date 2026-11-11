package com.notetalker.app.tts

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.notetalker.app.data.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class PlaybackStatus { IDLE, PLAYING, PAUSED }

data class PlaybackState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    /** Range (in the text handed to [TtsManager.play]) of the word being spoken, or -1. */
    val highlightStart: Int = -1,
    val highlightEnd: Int = -1,
    val engineMissing: Boolean = false,
)

/**
 * Wraps the platform [TextToSpeech] engine: play / pause / resume-from-last-word / stop for a whole
 * note, plus one-shot speaking of a text selection.
 */
@Singleton
class TtsManager @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: SettingsRepository,
    scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var ready = false
    private var pendingStart: (() -> Unit)? = null
    private var tts: TextToSpeech? = null

    @Volatile private var generation = 0
    private var fullText = ""
    @Volatile private var resumeOffset = 0
    private var chunkStarts = mutableListOf<Int>()
    @Volatile private var lastChunkIndex = -1
    private var rate = 1f
    private var pitch = 1f

    init {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                tts?.language = Locale.getDefault().takeIf {
                    tts?.isLanguageAvailable(it) ?: TextToSpeech.LANG_NOT_SUPPORTED >= TextToSpeech.LANG_AVAILABLE
                } ?: Locale.US
                tts?.setOnUtteranceProgressListener(listener)
                applyVoice()
                pendingStart?.invoke()
                pendingStart = null
            } else {
                _state.value = _state.value.copy(engineMissing = true)
            }
        }
        scope.launch { settings.ttsRate.collectLatest { rate = it; applyVoice() } }
        scope.launch { settings.ttsPitch.collectLatest { pitch = it; applyVoice() } }
    }

    private fun applyVoice() {
        tts?.setSpeechRate(rate)
        tts?.setPitch(pitch)
    }

    @SuppressLint("NewApi")
    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val (gen, idx) = parse(utteranceId) ?: return
            if (gen != generation) return
            resumeOffset = chunkStarts.getOrElse(idx) { resumeOffset }
        }

        override fun onDone(utteranceId: String?) {
            val (gen, idx) = parse(utteranceId) ?: return
            if (gen != generation) return
            if (idx == lastChunkIndex) {
                _state.value = _state.value.copy(
                    status = PlaybackStatus.IDLE, highlightStart = -1, highlightEnd = -1,
                )
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            val (gen, _) = parse(utteranceId) ?: return
            if (gen != generation) return
            _state.value = _state.value.copy(status = PlaybackStatus.IDLE, highlightStart = -1, highlightEnd = -1)
        }

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            val (gen, idx) = parse(utteranceId) ?: return
            if (gen != generation) return
            val base = chunkStarts.getOrElse(idx) { 0 }
            resumeOffset = base + start
            _state.value = _state.value.copy(highlightStart = base + start, highlightEnd = base + end)
        }
    }

    private fun parse(id: String?): Pair<Int, Int>? {
        val parts = id?.split("-") ?: return null
        if (parts.size != 3 || parts[0] != "note") return null
        return (parts[1].toIntOrNull() ?: return null) to (parts[2].toIntOrNull() ?: return null)
    }

    /** Starts reading [text] from the beginning. */
    fun play(text: String) {
        fullText = text
        resumeOffset = 0
        startAt(0)
    }

    fun pause() {
        if (_state.value.status != PlaybackStatus.PLAYING) return
        generation++
        tts?.stop()
        _state.value = _state.value.copy(status = PlaybackStatus.PAUSED)
    }

    /** Resumes from the start of the word that was being spoken when [pause] was called. */
    fun resume() {
        if (_state.value.status != PlaybackStatus.PAUSED) return
        startAt(resumeOffset)
    }

    fun stop() {
        generation++
        tts?.stop()
        _state.value = _state.value.copy(status = PlaybackStatus.IDLE, highlightStart = -1, highlightEnd = -1)
    }

    /** Speaks an arbitrary selection once; interrupts any note playback. */
    fun speakSelection(text: String) {
        if (text.isBlank()) return
        stop()
        val run = {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "sel-0-0")
            Unit
        }
        if (ready) run() else pendingStart = run
    }

    private fun startAt(offset: Int) {
        val run = {
            generation++
            val gen = generation
            tts?.stop()
            val chunks = chunk(fullText, offset)
            chunkStarts = chunks.map { it.first }.toMutableList()
            lastChunkIndex = chunks.lastIndex
            if (chunks.isEmpty()) {
                _state.value = _state.value.copy(status = PlaybackStatus.IDLE, highlightStart = -1, highlightEnd = -1)
            } else {
                _state.value = _state.value.copy(status = PlaybackStatus.PLAYING, highlightStart = -1, highlightEnd = -1)
                chunks.forEachIndexed { i, (_, text) ->
                    tts?.speak(
                        text,
                        if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                        Bundle(),
                        "note-$gen-$i",
                    )
                }
            }
        }
        if (ready) run() else pendingStart = run
    }

    /** Splits text into sentence-sized chunks, remembering where each starts in [text]. */
    private fun chunk(text: String, from: Int): List<Pair<Int, String>> {
        val result = mutableListOf<Pair<Int, String>>()
        val limit = minOf(TextToSpeech.getMaxSpeechInputLength() - 1, 1000)
        var start = from.coerceIn(0, text.length)
        var i = start
        while (i < text.length) {
            val c = text[i]
            val len = i - start + 1
            val atSentenceEnd = (c == '.' || c == '!' || c == '?' || c == '\n') && len >= 12
            if (atSentenceEnd || len >= limit || i == text.length - 1) {
                val piece = text.substring(start, i + 1)
                if (piece.isNotBlank()) result += start to piece
                start = i + 1
            }
            i++
        }
        return result
    }
}
