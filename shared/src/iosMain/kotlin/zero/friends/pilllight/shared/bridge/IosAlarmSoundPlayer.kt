package zero.friends.pilllight.shared.bridge

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.AudioToolbox.AudioServicesPlaySystemSound
import platform.Foundation.NSBundle
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.domain.repository.AlarmSoundPreviewPlayer

@OptIn(ExperimentalForeignApi::class)
class IosAlarmSoundPlayer : AlarmSoundPreviewPlayer {
    private var audioPlayer: AVAudioPlayer? = null

    override fun preview(sound: AlarmSound, mode: AlarmMode) {
        stopPreview()
        when (sound) {
            AlarmSound.VibrateOnly -> Unit
            AlarmSound.SystemDefault,
            is AlarmSound.DeviceUri,
            -> {
                AudioServicesPlaySystemSound(1007u)
            }
            is AlarmSound.BuiltIn -> {
                val url = NSBundle.mainBundle.URLForResource(
                    name = sound.preset.resourceKey,
                    withExtension = "wav",
                ) ?: run {
                    AudioServicesPlaySystemSound(1007u)
                    return
                }
                val session = AVAudioSession.sharedInstance()
                session.setCategory(AVAudioSessionCategoryPlayback, error = null)
                session.setActive(true, error = null)
                val player = AVAudioPlayer(contentsOfURL = url, error = null)
                audioPlayer = player
                player.prepareToPlay()
                player.play()
            }
        }
    }

    override fun stopPreview() {
        val player = audioPlayer
        audioPlayer = null
        if (player != null) {
            player.stop()
            AVAudioSession.sharedInstance().setActive(
                active = false,
                withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
                error = null,
            )
        }
    }
}
