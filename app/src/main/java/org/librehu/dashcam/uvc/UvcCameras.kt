package org.librehu.dashcam.uvc

import android.util.Log
import java.io.File

/** A USB camera: [id] = `uvc:<USB port>` (stable while it stays on the same port), its V4L2 node and name. */
data class UvcDevice(
    val id: String,
    val node: String,
    val name: String,
    val port: String,
)

/**
 * USB (UVC) cameras as V4L2 devices (`/sys/class/video4linux`, the kernel's uvcvideo driver), as in LibreHU-service.
 * The node is made readable with root when Android keeps it for the camera service.
 */
object UvcCameras {
    private const val TAG = "Dashcam-UVC"
    const val PREFIX = "uvc:"

    fun list(): List<UvcDevice> =
        File("/sys/class/video4linux")
            .listFiles()
            .orEmpty()
            .filter { it.name.startsWith("video") }
            .sortedBy { it.name.removePrefix("video").toIntOrNull() ?: 99 }
            .mapNotNull { dir ->
                val device = runCatching { File(dir, "device").canonicalFile }.getOrNull() ?: return@mapNotNull null
                if (!device.path.contains("/usb")) return@mapNotNull null
                // uvcvideo also makes metadata nodes (index 1): only the capture one.
                val index = runCatching { File(dir, "index").readText().trim().toInt() }.getOrDefault(0)
                if (index != 0) return@mapNotNull null
                val name = runCatching { File(dir, "name").readText().trim() }.getOrDefault(dir.name)
                UvcDevice(PREFIX + device.name, "/dev/${dir.name}", name, device.name)
            }

    fun resolve(id: String): UvcDevice? = list().firstOrNull { it.id == id }

    /** Lets this app open [node]: nothing when it already can, else root (chmod, SELinux rule for this app's domain). */
    fun grantAccess(node: String) {
        val f = File(node)
        if (f.canRead() && f.canWrite()) return
        val domain =
            runCatching { File("/proc/self/attr/current").readText().trim().trimEnd('\u0000').split(':').getOrNull(2) }
                .getOrNull() ?: "untrusted_app"
        val rule = "allow $domain video_device chr_file { open read write ioctl map getattr }"
        val ok =
            Root.run(
                "chmod 666 $node; " +
                    "(command -v magiskpolicy >/dev/null && magiskpolicy --live '$rule') || " +
                    "(command -v supolicy >/dev/null && supolicy --live '$rule') || " +
                    "(command -v ksud >/dev/null && ksud sepolicy patch '$rule') || true",
            )
        Log.i(TAG, "access to $node for $domain: $ok")
    }
}

/** Minimal `su -c` runner (KernelSU, Magisk or SuperSU). */
object Root {
    fun run(command: String): Boolean =
        try {
            val p = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            p.inputStream.bufferedReader().readText()
            p.waitFor() == 0
        } catch (_: Exception) {
            false
        }
}
