package org.librehu.dashcam.uvc

import android.util.Log
import org.librehu.dashcam.Su
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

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

/**
 * Runs a command as root, whatever the root of the unit ([Su]: KernelSU, Magisk, SuperSU, or the old su of some stock
 * ROMs). The root manager may show a prompt: a minute at most, and stopping the recording (thread interrupted) ends the
 * wait at once.
 */
object Root {
    private const val TIMEOUT_S = 60L

    fun run(command: String): Boolean {
        val (exit, output) = exec(command) ?: return false
        if (exit == 0) return true
        // The old su refused « -c » before running anything: once more in its form.
        return Su.refused(output) && exec(command)?.first == 0
    }

    private fun exec(command: String): Pair<Int, String>? {
        val p =
            try {
                ProcessBuilder(*Su.argv(command)).redirectErrorStream(true).start()
            } catch (_: Exception) {
                return null
            }
        return try {
            p.outputStream.close()
            val text = StringBuffer()
            val reader = thread(isDaemon = true) { runCatching { text.append(p.inputStream.bufferedReader().readText()) } }
            if (p.waitFor(TIMEOUT_S, TimeUnit.SECONDS)) {
                reader.join(1000)
                p.exitValue() to text.toString()
            } else {
                null
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: Exception) {
            null
        } finally {
            p.destroy()
        }
    }
}
