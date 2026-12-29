package zero.friends.pilllight.alarm

import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.ContextCompat
import timber.log.Timber
import zero.friends.pilllight.R
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmPreferences
import zero.friends.pilllight.core.model.AlarmRingBehavior
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.core.model.BuiltInAlarmSound
import zero.friends.pilllight.domain.repository.AlarmSoundPreviewPlayer
import zero.friends.pilllight.shared.bridge.AnalyticsRegistry

object AlarmSoundResources {
    fun rawResIdFor(preset: BuiltInAlarmSound): Int = when (preset) {
        BuiltInAlarmSound.CHIME -> R.raw.alarm_chime
        BuiltInAlarmSound.BELL -> R.raw.alarm_bell
        BuiltInAlarmSound.BRIGHT -> R.raw.alarm_bright
        BuiltInAlarmSound.URGENT -> R.raw.alarm_urgent
    }

    fun resolveSoundUri(context: Context, sound: AlarmSound, mode: AlarmMode): Uri? = when (sound) {
        AlarmSound.VibrateOnly -> null
        AlarmSound.SystemDefault -> {
            val type = if (mode == AlarmMode.STRONG) {
                RingtoneManager.TYPE_ALARM
            } else {
                RingtoneManager.TYPE_NOTIFICATION
            }
            RingtoneManager.getDefaultUri(type)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
        is AlarmSound.BuiltIn -> Uri.Builder()
            .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(context.packageName)
            .appendPath(rawResIdFor(sound.preset).toString())
            .build()
        is AlarmSound.DeviceUri -> {
            val parsed = runCatching { Uri.parse(sound.uri.trim()) }.getOrNull()
            if (parsed != null && AlarmUriValidator.isAllowedRingtoneUri(context.packageName, parsed)) {
                parsed
            } else {
                resolveSoundUri(context, AlarmSound.SystemDefault, mode)
            }
        }
    }
}

class AlarmAudioController(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var timeoutRunnable: Runnable? = null
    private var playbackGeneration: Long = 0L

    fun start(
        preferences: AlarmPreferences,
        onFinished: () -> Unit,
    ) {
        stop()
        val currentGen = ++playbackGeneration

        val isStrong = preferences.mode == AlarmMode.STRONG
        val shouldLoop = preferences.ringBehavior == AlarmRingBehavior.CONTINUOUS
        val audioManager = ContextCompat.getSystemService(context, AudioManager::class.java)
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        val bypassSilent = isStrong && preferences.strongBypassSilentMode
        val isVibrateOnly = preferences.sound is AlarmSound.VibrateOnly
        val allowSound = !isVibrateOnly && (bypassSilent || ringerMode == AudioManager.RINGER_MODE_NORMAL)
        val allowVibrate = (preferences.vibrateEnabled || isVibrateOnly) &&
            (bypassSilent || ringerMode != AudioManager.RINGER_MODE_SILENT)

        if (allowVibrate) {
            startVibration(repeat = shouldLoop)
        }

        if (allowSound) {
            val fallbackChain = buildFallbackChain(preferences.sound)
            requestAudioFocus(audioManager, isStrong)
            playFromChain(
                chain = fallbackChain,
                index = 0,
                mode = preferences.mode,
                loop = shouldLoop,
                generation = currentGen,
                onFinished = onFinished,
            )
        }

        val timeoutMs = when {
            shouldLoop -> AlarmConstants.RINGING_TIMEOUT_MS
            allowSound -> 15_000L
            allowVibrate -> 2_500L
            else -> 100L
        }
        timeoutRunnable = Runnable {
            if (currentGen != playbackGeneration) return@Runnable
            stop()
            onFinished()
        }.also { runnable ->
            mainHandler.postDelayed(runnable, timeoutMs)
        }
    }

    fun stop() {
        playbackGeneration += 1L
        val pendingTimeout = timeoutRunnable
        timeoutRunnable = null
        if (pendingTimeout != null) {
            mainHandler.removeCallbacks(pendingTimeout)
        }

        releaseMediaPlayer()
        abandonAudioFocus()

        val activeVibrator = vibrator
        vibrator = null
        if (activeVibrator != null) {
            runCatching { activeVibrator.cancel() }
        }
    }

    private fun buildFallbackChain(primary: AlarmSound): List<AlarmSound> = buildList {
        add(primary)
        if (primary !is AlarmSound.SystemDefault) {
            add(AlarmSound.SystemDefault)
        }
        val chime = AlarmSound.BuiltIn(BuiltInAlarmSound.CHIME)
        if (primary != chime) {
            add(chime)
        }
    }

    private fun playFromChain(
        chain: List<AlarmSound>,
        index: Int,
        mode: AlarmMode,
        loop: Boolean,
        generation: Long,
        onFinished: () -> Unit,
    ) {
        if (generation != playbackGeneration) return
        if (index >= chain.size) {
            stop()
            onFinished()
            return
        }
        val sound = chain[index]
        val uri = AlarmSoundResources.resolveSoundUri(context, sound, mode)
        if (uri == null) {
            playFromChain(chain, index + 1, mode, loop, generation, onFinished)
            return
        }

        releaseMediaPlayer()
        val usage = if (mode == AlarmMode.STRONG) {
            AudioAttributes.USAGE_ALARM
        } else {
            AudioAttributes.USAGE_NOTIFICATION
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val player = MediaPlayer()
        try {
            player.setAudioAttributes(attrs)
            player.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            player.setDataSource(context, uri)
            player.isLooping = loop
            player.setOnPreparedListener { prepared ->
                if (generation != playbackGeneration || mediaPlayer !== prepared) {
                    runCatching { prepared.release() }
                    return@setOnPreparedListener
                }
                runCatching { prepared.start() }.onFailure { error ->
                    Timber.w(error, "Alarm MediaPlayer.start failed: %s", sound.label)
                    AnalyticsRegistry.current().recordNonFatal(
                        tag = "alarm_audio_start_error",
                        message = error::class.simpleName ?: "Throwable",
                        throwable = error,
                    )
                    playFromChain(chain, index + 1, mode, loop, generation, onFinished)
                }
            }
            player.setOnCompletionListener {
                if (!loop && generation == playbackGeneration) {
                    mainHandler.post {
                        if (generation == playbackGeneration) {
                            stop()
                            onFinished()
                        }
                    }
                }
            }
            player.setOnErrorListener { _, what, extra ->
                Timber.w("Alarm MediaPlayer error: sound=%s what=%d extra=%d", sound.label, what, extra)
                mainHandler.post {
                    if (generation == playbackGeneration) {
                        playFromChain(chain, index + 1, mode, loop, generation, onFinished)
                    }
                }
                true
            }
            mediaPlayer = player
            player.prepareAsync()
        } catch (error: Throwable) {
            runCatching { player.release() }
            if (mediaPlayer === player) {
                mediaPlayer = null
            }
            Timber.w(error, "Failed to prepare alarm sound: %s", sound.label)
            AnalyticsRegistry.current().recordNonFatal(
                tag = "alarm_audio_prepare_error",
                message = error::class.simpleName ?: "Throwable",
                throwable = error,
            )
            playFromChain(chain, index + 1, mode, loop, generation, onFinished)
        }
    }

    private fun releaseMediaPlayer() {
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            runCatching {
                if (player.isPlaying) player.stop()
            }
            runCatching { player.release() }
                .onFailure { Timber.w(it, "Failed to release MediaPlayer") }
        }
    }

    private fun requestAudioFocus(audioManager: AudioManager?, isStrong: Boolean) {
        if (audioManager == null) return
        val usage = if (isStrong) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION
        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener {}
            .build()
        audioFocusRequest = focusReq
        runCatching { audioManager.requestAudioFocus(focusReq) }
    }

    private fun abandonAudioFocus() {
        val focusReq = audioFocusRequest
        audioFocusRequest = null
        if (focusReq != null) {
            val audioManager = ContextCompat.getSystemService(context, AudioManager::class.java)
            runCatching { audioManager?.abandonAudioFocusRequest(focusReq) }
        }
    }

    private fun startVibration(repeat: Boolean) {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.getSystemService(context, VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vib.hasVibrator()) return
        vibrator = vib

        val timings = longArrayOf(0L, 450L, 250L, 450L, 650L)
        val effect = VibrationEffect.createWaveform(timings, if (repeat) 0 else -1)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(effect, attrs)
            }
        }
    }
}

class AndroidAlarmSoundPlayer(
    private val context: Context,
) : AlarmSoundPreviewPlayer {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var controller: AlarmAudioController? = null
    private var stopRunnable: Runnable? = null

    override fun preview(sound: AlarmSound, mode: AlarmMode) {
        mainHandler.post {
            stopPreviewInternal()
            val next = AlarmAudioController(context)
            controller = next
            next.start(
                preferences = AlarmPreferences(
                    mode = mode,
                    ringBehavior = AlarmRingBehavior.ONCE,
                    sound = sound,
                    vibrateEnabled = sound is AlarmSound.VibrateOnly,
                    strongBypassSilentMode = true,
                ),
                onFinished = ::stopPreviewInternal,
            )
            stopRunnable = Runnable(::stopPreviewInternal).also {
                mainHandler.postDelayed(it, AlarmConstants.PREVIEW_TIMEOUT_MS)
            }
        }
    }

    override fun stopPreview() {
        mainHandler.post(::stopPreviewInternal)
    }

    private fun stopPreviewInternal() {
        val pendingStop = stopRunnable
        stopRunnable = null
        if (pendingStop != null) {
            mainHandler.removeCallbacks(pendingStop)
        }
        val activeController = controller
        controller = null
        if (activeController != null) {
            activeController.stop()
        }
    }
}
