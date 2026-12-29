package zero.friends.pilllight.shared.bridge

import kotlin.concurrent.Volatile
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.data.NoOpAlarmSoundPreviewPlayer
import zero.friends.pilllight.domain.repository.AlarmSoundPreviewPlayer

object AlarmSoundPreviewRegistry {
    @Volatile
    private var delegate: AlarmSoundPreviewPlayer = NoOpAlarmSoundPreviewPlayer

    fun install(player: AlarmSoundPreviewPlayer) {
        delegate = player
    }

    fun reset() {
        delegate = NoOpAlarmSoundPreviewPlayer
    }

    fun current(): AlarmSoundPreviewPlayer = delegate

    fun delegatingPlayer(): AlarmSoundPreviewPlayer = object : AlarmSoundPreviewPlayer {
        override fun preview(sound: AlarmSound, mode: AlarmMode) =
            current().preview(sound, mode)

        override fun stopPreview() =
            current().stopPreview()
    }
}
