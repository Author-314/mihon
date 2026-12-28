package mihon.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.jetbrains.skia.Image

internal suspend fun decodeImage(bytes: ByteArray): ImageBitmap = runInterruptible(Dispatchers.IO) {
    val encoded = if (isAvif(bytes)) decodeAvif(bytes) else bytes
    Image.makeFromEncoded(encoded).use { it.toComposeImageBitmap() }
}

private fun isAvif(bytes: ByteArray): Boolean {
    if (bytes.size < 12 || bytes.decodeToString(4, 8) != "ftyp") return false
    val end = minOf(bytes.size, 48)
    return (8..end - 4 step 4).any { offset ->
        val brand = bytes.decodeToString(offset, offset + 4)
        brand == "avif" || brand == "avis"
    }
}

private fun decodeAvif(bytes: ByteArray): ByteArray {
    val directory = System.getenv("MIHON_LIBAVIF_BUNDLE")?.let { Path.of(it) }
        ?: System.getProperty("compose.application.resources.dir")?.let { Path.of(it, "avif") }
        ?: error("The AVIF decoder is missing.")
    val executable = directory.resolve("avifdec.exe")
    check(Files.isRegularFile(executable)) { "The AVIF decoder is missing." }

    val work = Files.createTempDirectory("mihon-avif-")
    val source = work.resolve("page.avif")
    val result = work.resolve("page.png")
    try {
        Files.write(source, bytes)
        val decoder = ProcessBuilder(
            executable.toString(),
            "--jobs", "2",
            "--size-limit", "40000000",
            "--png-compress", "0",
            source.toString(), result.toString(),
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            check(decoder.waitFor(20, TimeUnit.SECONDS) && decoder.exitValue() == 0) {
                "The AVIF page could not be decoded."
            }
            return Files.readAllBytes(result)
        } finally {
            if (decoder.isAlive) decoder.destroyForcibly().waitFor()
        }
    } finally {
        Files.deleteIfExists(source)
        Files.deleteIfExists(result)
        Files.deleteIfExists(work)
    }
}
