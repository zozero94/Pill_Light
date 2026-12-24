package zero.friends.pilllight.core.designsystem

import coil3.request.ImageRequest

expect fun ImageRequest.Builder.disableHardwareBitmapForCrop(): ImageRequest.Builder
