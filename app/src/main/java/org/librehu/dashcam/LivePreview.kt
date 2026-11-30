package org.librehu.dashcam

import kotlinx.coroutines.flow.MutableStateFlow

/** Last preview picture of the camera being recorded (JPEG), for the live screen. */
object LivePreview {
    val jpeg = MutableStateFlow<ByteArray?>(null)
}
