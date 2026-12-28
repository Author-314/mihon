package mihon.desktop

import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.isRegularFile
import kotlin.io.path.pathString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val dataDirectory: Path
    get() = Path.of(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "Mihon Desktop")

internal class Engine : AutoCloseable {
    private var process: Process? = null
    private var dataLock: java.nio.channels.FileLock? = null
    private var shutdownHook: Thread? = null

    suspend fun start(): Suwayomi = withContext(Dispatchers.IO) {
        val bundle = System.getenv("MIHON_SUWAYOMI_BUNDLE")?.let { Path.of(it) }
            ?: System.getProperty("compose.application.resources.dir")?.let { Path.of(it, "engine") }
            ?: error("Set MIHON_SUWAYOMI_BUNDLE to the extracted Windows engine for a development run.")
        val javaExecutable = bundle.resolve("jre/bin/java.exe")
        val jar = bundle.resolve("bin/Suwayomi-Server.jar")
        check(javaExecutable.isRegularFile() && jar.isRegularFile()) { "The Windows extension engine is missing. Reinstall Mihon." }

        val profile = dataDirectory.resolve("engine")
        Files.createDirectories(profile)
        val log = dataDirectory.resolve("engine.log")
        val channel = java.nio.channels.FileChannel.open(dataDirectory.resolve("app.lock"), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE)
        try {
            dataLock = channel.tryLock() ?: error("Mihon for Windows is already open.")
        } catch (failure: Exception) {
            channel.close()
            throw failure
        }
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val settings = mapOf(
            "rootDir" to profile.pathString,
            "ip" to "127.0.0.1",
            "port" to port,
            "initialOpenInBrowserEnabled" to false,
            "systemTrayEnabled" to false,
            "webUIEnabled" to false,
        ).map { (key, value) -> "-Dsuwayomi.tachidesk.config.server.$key=$value" }
        try {
            val child = ProcessBuilder(listOf(javaExecutable.pathString) + settings + listOf("-jar", jar.pathString))
                .directory(profile.toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start()
            process = child
            shutdownHook = Thread { child.destroy() }.also { Runtime.getRuntime().addShutdownHook(it) }
            val api = Suwayomi(URI("http://127.0.0.1:$port/"))
            repeat(90) {
                check(child.isAlive) { "The extension engine stopped. See $log." }
                if (api.isReady()) return@withContext api
                delay(500)
            }
            error("The extension engine did not start. See $log.")
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    override fun close() {
        val child = process
        val hook = shutdownHook
        process = null
        shutdownHook = null
        if (hook != null) Runtime.getRuntime().removeShutdownHook(hook)
        if (child != null && child.isAlive) {
            child.destroy()
            if (!child.waitFor(3, TimeUnit.SECONDS)) child.destroyForcibly().waitFor()
        }
        dataLock?.channel()?.close()
        dataLock = null
    }
}
