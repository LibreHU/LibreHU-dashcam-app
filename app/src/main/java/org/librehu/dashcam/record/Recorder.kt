package org.librehu.dashcam.record

import java.io.File

/** What a recorder tells the service. Calls may come from the recorder's own thread. */
interface RecorderListener {
    /** File for a new segment ([extension] = avi or mp4), after old loop segments were deleted to make room. */
    fun newFile(extension: String): File

    fun segmentStarted(file: File)

    fun segmentClosed(file: File)

    /** Last preview picture (JPEG bytes), a few per second. */
    fun preview(jpeg: ByteArray)

    fun error(message: String)
}

interface Recorder {
    fun start()

    fun stop()
}
