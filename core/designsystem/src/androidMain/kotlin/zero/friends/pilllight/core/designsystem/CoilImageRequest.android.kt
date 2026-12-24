package zero.friends.pilllight.core.designsystem

import coil3.request.ImageRequest
import coil3.request.allowHardware

actual fun ImageRequest.Builder.disableHardwareBitmapForCrop(): ImageRequest.Builder =
    allowHardware(false)
