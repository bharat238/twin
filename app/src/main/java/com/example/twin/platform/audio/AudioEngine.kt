package com.example.twin.platform.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.SoundPool
import android.os.Build
import com.example.twin.domain.model.GameSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Procedural 16-bit 44.1 kHz PCM synthesizer:
 * - Crisp mono SoundPool SFX for gameplay & UI
 * - Stereo 20-second ambient-electronic app soundtrack via [MusicComposer]
 */
class AudioEngine(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val sampleRate = 44100
    @Volatile private var soundPool: SoundPool? = null
    private val soundIds = HashMap<String, Int>(16)
    private val sfxExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var ready = false
    @Volatile private var settings = GameSettings()
    @Volatile private var adMuted = false
    @Volatile private var duckedForFocus = false

    private var padJob: Job? = null
    @Volatile private var padTrack: AudioTrack? = null
    @Volatile private var ambientActive = false
    @Volatile private var cachedStereoMusicBytes: ByteArray? = null
    private val musicBuildMutex = Mutex()
    private var focusRequest: Any? = null

    private val audioManager: AudioManager?
        get() = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                duckedForFocus = false
                stopAmbientPlaybackOnly()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duckedForFocus = true
                runCatching { padTrack?.setVolume(effectiveMusicVolume()) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                duckedForFocus = false
                runCatching { padTrack?.setVolume(effectiveMusicVolume()) }
            }
        }
    }

    // Pentatonic frequencies (C5, D5, E5, G5, A5, C6) for Sync levels 0..5
    private val pentatonicHz = doubleArrayOf(523.25, 587.33, 659.25, 783.99, 880.00, 1046.50)

    fun initializeAsync() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val pool = SoundPool.Builder()
                    .setMaxStreams(8)
                    .setAudioAttributes(attrs)
                    .build()
                val dir = File(context.cacheDir, "twin_sfx").apply { mkdirs() }

                for (lvl in pentatonicHz.indices) {
                    val f = writeWav(File(dir, "pass_$lvl.wav"), synthBlip(pentatonicHz[lvl], 0.085))
                    soundIds["pass_$lvl"] = pool.load(f.absolutePath, 1)
                }
                soundIds["perfect"] = pool.load(writeWav(File(dir, "perfect.wav"), synthSparkle()).absolutePath, 1)
                soundIds["nearmiss"] = pool.load(writeWav(File(dir, "nearmiss.wav"), synthNearMiss()).absolutePath, 1)
                soundIds["death"] = pool.load(writeWav(File(dir, "death.wav"), synthDeath()).absolutePath, 1)
                soundIds["zone"] = pool.load(writeWav(File(dir, "zone.wav"), synthZone()).absolutePath, 1)
                soundIds["ui_tap"] = pool.load(writeWav(File(dir, "ui_tap.wav"), synthBlip(420.0, 0.032)).absolutePath, 1)
                soundIds["newbest"] = pool.load(writeWav(File(dir, "newbest.wav"), synthNewBest()).absolutePath, 1)
                soundIds["unlock"] = pool.load(writeWav(File(dir, "unlock.wav"), synthUnlock()).absolutePath, 1)
                soundIds["syncbreak"] = pool.load(writeWav(File(dir, "syncbreak.wav"), synthSyncBreak()).absolutePath, 1)

                soundPool = pool
                ready = true
            }
        }
    }

    fun updateSettings(newSettings: GameSettings) {
        val prev = settings
        val audioChanged = prev.masterMute != newSettings.masterMute ||
            prev.musicVolume != newSettings.musicVolume ||
            prev.sfxVolume != newSettings.sfxVolume
        if (!audioChanged) return
        val wasMutedOrZero = prev.masterMute || prev.musicVolume <= 0.01f
        settings = newSettings
        val nowMutedOrZero = newSettings.masterMute || newSettings.musicVolume <= 0.01f
        if (nowMutedOrZero) {
            stopAmbientPlaybackOnly()
        } else if (ambientActive) {
            if (wasMutedOrZero || padTrack == null) {
                startAmbientIfAllowed()
            } else if (prev.musicVolume != newSettings.musicVolume) {
                val track = padTrack
                val vol = effectiveMusicVolume()
                if (track != null) {
                    sfxExecutor.execute { runCatching { track.setVolume(vol) } }
                }
            }
        }
    }

    fun setAdMuted(muted: Boolean) {
        adMuted = muted
        if (muted) {
            stopAmbientPlaybackOnly()
        } else if (ambientActive) {
            startAmbientIfAllowed()
        }
    }

    fun playPass(syncLevel: Int) {
        val lvl = syncLevel.coerceIn(0, pentatonicHz.lastIndex)
        playSfx("pass_$lvl", 0.7f)
    }

    fun playPerfect(syncLevel: Int) {
        playPass(syncLevel)
        playSfx("perfect", 0.65f)
    }

    fun playNearMiss() = playSfx("nearmiss", 0.75f)
    fun playDeath() = playSfx("death", 0.95f)
    fun playZone() = playSfx("zone", 0.75f)
    fun playUiTap() = playSfx("ui_tap", 0.4f)
    fun playNewBest() = playSfx("newbest", 0.85f)
    fun playUnlock() = playSfx("unlock", 0.85f)
    fun playSyncBreak() = playSfx("syncbreak", 0.45f)

    fun startAmbientIfAllowed() {
        ambientActive = true
        if (settings.masterMute || settings.musicVolume <= 0.01f || adMuted) return
        if (padJob?.isActive == true) return

        padJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val mgr = audioManager
                if (padTrack == null && mgr?.isMusicActive == true && settings.musicVolume < 0.2f) {
                    return@runCatching
                }
                val musicBytes = getOrBuildStereoMusicBytes()
                if (!isActive || !ambientActive || settings.masterMute || adMuted || settings.musicVolume <= 0.01f) {
                    return@runCatching
                }

                requestMusicAudioFocus(mgr)
                val frameCount = MusicComposer.TOTAL_FRAMES
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, musicBytes.size))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(musicBytes, 0, musicBytes.size)
                track.setLoopPoints(0, frameCount, -1)
                track.setVolume(0f)
                track.play()
                padTrack = track

                // Smooth 280ms fade-in
                val fadeSteps = 14
                for (step in 1..fadeSteps) {
                    if (!isActive || !ambientActive || settings.masterMute || adMuted) break
                    val target = effectiveMusicVolume() * (step.toFloat() / fadeSteps)
                    runCatching { track.setVolume(target) }
                    delay(20)
                }

                while (isActive && ambientActive && !settings.masterMute && !adMuted && settings.musicVolume > 0.01f) {
                    delay(250)
                }
            }
        }
    }

    fun stopAmbient() {
        ambientActive = false
        stopAmbientPlaybackOnly()
    }

    private fun stopAmbientPlaybackOnly() {
        padJob?.cancel()
        padJob = null
        val track = padTrack
        padTrack = null
        if (track != null || focusRequest != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
                abandonMusicAudioFocus()
            }
        }
    }

    private suspend fun getOrBuildStereoMusicBytes(): ByteArray {
        cachedStereoMusicBytes?.let { return it }
        return musicBuildMutex.withLock {
            cachedStereoMusicBytes?.let { return@withLock it }
            val dir = File(context.cacheDir, "twin_sfx").apply { mkdirs() }
            val cacheFile = File(dir, "app_music_v2.pcm")
            val expectedBytes = MusicComposer.TOTAL_FRAMES * 4
            if (cacheFile.exists() && cacheFile.length() == expectedBytes.toLong()) {
                val loaded = runCatching {
                    FileInputStream(cacheFile).use { it.readBytes() }
                }.getOrNull()
                if (loaded != null && loaded.size == expectedBytes) {
                    cachedStereoMusicBytes = loaded
                    return@withLock loaded
                }
            }

            val pcm = MusicComposer.composeInterleavedStereo()
            val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (s in pcm) bytes.putShort(s)
            val arr = bytes.array()
            runCatching {
                FileOutputStream(cacheFile).use { it.write(arr) }
            }
            cachedStereoMusicBytes = arr
            arr
        }
    }

    private fun requestMusicAudioFocus(mgr: AudioManager?) {
        if (mgr == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusRequest = req
            runCatching { mgr.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                mgr.requestAudioFocus(
                    focusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        }
    }

    private fun abandonMusicAudioFocus() {
        val mgr = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest as? AudioFocusRequest
            if (req != null) {
                runCatching { mgr.abandonAudioFocusRequest(req) }
                focusRequest = null
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching { mgr.abandonAudioFocus(focusListener) }
        }
    }

    private fun playSfx(key: String, gain: Float) {
        if (!ready || settings.masterMute || adMuted) return
        val vol = (settings.sfxVolume * gain).coerceIn(0f, 1f)
        if (vol <= 0.01f) return
        val pool = soundPool ?: return
        val id = soundIds[key] ?: return
        // SoundPool.play performs Binder IPC to AudioFlinger; run off the UI/render thread.
        sfxExecutor.execute {
            runCatching { pool.play(id, vol, vol, 1, 0, 1.0f) }
        }
    }

    private fun effectiveMusicVolume(): Float {
        if (settings.masterMute || adMuted) return 0f
        val duck = if (duckedForFocus) 0.25f else 1.0f
        return (settings.musicVolume * 0.65f * duck).coerceIn(0f, 1f)
    }

    private fun synthBlip(freqHz: Double, durSec: Double): ShortArray {
        val n = (sampleRate * durSec).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 36.0) * minOf(1.0, t / 0.004)
            val s = sin(2.0 * PI * freqHz * t) * env
            out[i] = (s * 24000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthSparkle(): ShortArray {
        val dur = 0.14
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 24.0) * minOf(1.0, t / 0.003)
            val s = (sin(2.0 * PI * 1318.5 * t) * 0.6 + sin(2.0 * PI * 1975.5 * t) * 0.4) * env
            out[i] = (s * 21000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthNearMiss(): ShortArray {
        val dur = 0.09
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val rnd = Random(7)
        var lp = 0.0
        for (i in 0 until n) {
            val env = sin(PI * (i.toDouble() / n))
            val white = rnd.nextDouble() * 2.0 - 1.0
            lp = lp * 0.75 + white * 0.25
            out[i] = (lp * env * 16000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthDeath(): ShortArray {
        val dur = 0.22
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val freq = 190.0 * exp(-t * 7.5) + 48.0
            phase += 2.0 * PI * freq / sampleRate
            val env = exp(-t * 13.0) * minOf(1.0, t / 0.004)
            out[i] = (sin(phase) * env * 27000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthZone(): ShortArray = synthTwoNotes(523.25, 783.99, 0.26)
    private fun synthNewBest(): ShortArray = synthArp(doubleArrayOf(523.25, 659.25, 783.99), 0.30)
    private fun synthUnlock(): ShortArray = synthArp(doubleArrayOf(587.33, 739.99, 880.0, 1174.66), 0.36)
    private fun synthSyncBreak(): ShortArray = synthTwoNotes(523.25, 392.00, 0.14)

    private fun synthTwoNotes(f1: Double, f2: Double, dur: Double): ShortArray =
        synthArp(doubleArrayOf(f1, f2), dur)

    private fun synthArp(freqs: DoubleArray, dur: Double): ShortArray {
        val n = (sampleRate * dur).toInt()
        val out = ShortArray(n)
        val step = n / freqs.size
        for (i in 0 until n) {
            val idx = (i / step).coerceAtMost(freqs.lastIndex)
            val localT = (i % step).toDouble() / sampleRate
            val env = exp(-localT * 12.0) * minOf(1.0, localT / 0.005)
            val s = sin(2.0 * PI * freqs[idx] * (i.toDouble() / sampleRate)) * env
            out[i] = (s * 20000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun writeWav(file: File, pcm: ShortArray): File {
        val dataBytes = pcm.size * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray())
        buf.putInt(36 + dataBytes)
        buf.put("WAVEfmt ".toByteArray())
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(1)
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray())
        buf.putInt(dataBytes)
        for (s in pcm) buf.putShort(s)
        FileOutputStream(file).use { it.write(buf.array()) }
        return file
    }
}
