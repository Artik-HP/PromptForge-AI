package app.promptforge.desktop

import app.promptforge.studio.*
import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/** Unsaved work: studio, editor, master prompt builder and assistant chat. Never part of a backup. */
@Serializable
data class DesktopDrafts(
    val concept: String = "",
    val options: GenerationOptions? = null,
    val projectId: String = "",
    val interview: Interview? = null,
    val editor: EditorState? = null,
    val master: MasterSpec = MasterSpec(),
    val chat: List<ChatTurn> = emptyList(),
    val app: AppSpec = AppSpec(),
    val auto: Boolean = true,
    val repo: RepoAttachment? = null
)

@Serializable
data class EditorState(val base: Prompt, val title: String, val body: String, val format: Format, val uncommitted: Boolean = false) {
    val dirty: Boolean get() = uncommitted && body.isNotBlank() || title != base.title || body != base.body || format != base.format
}

fun defaultDataDirectory(): Path =
    System.getenv("APPDATA")?.takeIf { it.isNotBlank() }?.let { Paths.get(it, "PromptForge AI") }
        ?: Paths.get(System.getProperty("user.home"), ".promptforge")

/** Held while the app runs. Two copies would overwrite each other's files, so the second one does not start. */
fun lockDataDirectory(directory: Path = defaultDataDirectory()): AutoCloseable? {
    val channel = try {
        Files.createDirectories(directory)
        FileChannel.open(directory.resolve("app.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    } catch (_: java.io.IOException) { return AutoCloseable {} }
    val lock = try { channel.tryLock() } catch (_: OverlappingFileLockException) { null } catch (_: java.io.IOException) { return channel }
    if (lock == null) channel.close()
    return if (lock == null) null else channel
}

/**
 * JSON files in the user's profile. Every write goes to a temporary file first and then
 * replaces the old one, so a crash leaves either the previous or the new version.
 */
class DesktopStore(val directory: Path = defaultDataDirectory()) {
    private val archiveFile = directory.resolve("workspace.json")
    private val draftsFile = directory.resolve("drafts.json")

    /** The archive and whether a damaged file had to be set aside. */
    fun readArchive(): Pair<Archive, Boolean> = read(archiveFile, Archive.serializer(), ::Archive)
    /** Only looks: unlike [readArchive] it never moves a file that another copy of the app may be using. */
    fun readSettings(): Settings = wireJson.decodeFromString(Archive.serializer(), Files.readString(archiveFile)).settings
    fun readDrafts(): Pair<DesktopDrafts, Boolean> = read(draftsFile, DesktopDrafts.serializer(), ::DesktopDrafts)
    fun writeArchive(archive: Archive) = write(archiveFile, wireJson.encodeToString(Archive.serializer(), archive))
    fun writeDrafts(drafts: DesktopDrafts) = write(draftsFile,
        wireJson.encodeToString(DesktopDrafts.serializer(), drafts.copy(chat = drafts.chat.takeLast(MAX_CHAT_TURNS))))

    /** Also removes damaged and temporary copies: they hold the same texts. */
    fun erase() {
        if (!Files.isDirectory(directory)) return
        val copies = Files.list(directory).use { files ->
            files.filter { file -> listOf(archiveFile, draftsFile).any { file.fileName.toString().startsWith(it.fileName.toString()) } && Files.isRegularFile(file) }.toList()
        }
        copies.forEach { Files.deleteIfExists(it) }
    }

    private fun <T> read(file: Path, serializer: KSerializer<T>, empty: () -> T): Pair<T, Boolean> {
        if (!Files.exists(file)) return empty() to false
        return try {
            wireJson.decodeFromString(serializer, Files.readString(file)) to false
        } catch (_: Exception) {
            // Keep the damaged file for manual recovery instead of overwriting it with empty data.
            val aside = file.resolveSibling("${file.fileName}.corrupt-${System.currentTimeMillis()}")
            Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING)
            empty() to true
        }
    }

    private fun write(file: Path, text: String) {
        Files.createDirectories(directory)
        val temporary = file.resolveSibling("${file.fileName}.tmp")
        Files.writeString(temporary, text)
        try {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

/** Provider keys encrypted with Windows DPAPI for the current user and bound to the profile's address. */
class DesktopKeys(directory: Path = defaultDataDirectory()) {
    private val keys = directory.resolve("provider_credentials")

    private fun name(profile: ProviderProfile): String {
        require(profile.id.matches(Regex("[a-zA-Z0-9_-]{1,70}")))
        return MessageDigest.getInstance("SHA-256").digest((profile.id + ":" + profile.baseUrl).toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    @Synchronized fun put(profile: ProviderProfile, value: String) {
        require(value.isNotBlank() && value.length <= 4096 && value.all { it.code in 32..126 }) { "key_invalid" }
        val name = name(profile)
        val sealed = Crypt32Util.cryptProtectData(value.toByteArray(), name.toByteArray(), UI_FORBIDDEN, "PromptForge AI", null)
        Files.createDirectories(keys)
        val temporary = keys.resolve("$name.tmp")
        Files.write(temporary, sealed)
        Files.move(temporary, keys.resolve(name), StandardCopyOption.REPLACE_EXISTING)
    }

    @Synchronized fun get(profile: ProviderProfile): String? {
        val name = name(profile)
        val file = keys.resolve(name)
        if (!Files.exists(file)) return null
        return try {
            Crypt32Util.cryptUnprotectData(Files.readAllBytes(file), name.toByteArray(), UI_FORBIDDEN, null).decodeToString()
        } catch (_: Exception) {
            throw IllegalStateException("key_invalid")
        }
    }

    @Synchronized fun delete(profile: ProviderProfile) { Files.deleteIfExists(keys.resolve(name(profile))) }

    @Synchronized fun clear() {
        if (Files.isDirectory(keys)) Files.list(keys).use { files -> files.forEach { Files.deleteIfExists(it) } }
    }

    private companion object { const val UI_FORBIDDEN = 1 }
}
