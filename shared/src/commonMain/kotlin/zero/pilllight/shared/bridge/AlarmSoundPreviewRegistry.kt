package zero.pilllight.shared.bridge

import kotlin.concurrent.Volatile
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.data.NoOpAlarmSoundPreviewPlayer
import zero.pilllight.domain.repository.AlarmSoundPreviewPlayer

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
