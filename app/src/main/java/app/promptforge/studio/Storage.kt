package app.promptforge.studio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Entity(primaryKeys = ["kind", "id"])
data class Stored(val kind: String, val id: String, val payload: String)

@Dao
interface StoreDao {
    @Query("SELECT * FROM Stored") fun observe(): Flow<List<Stored>>
    @Query("SELECT * FROM Stored") suspend fun all(): List<Stored>
    @Query("SELECT * FROM Stored WHERE kind = :kind AND id = :id") suspend fun find(kind: String, id: String): Stored?
    @Upsert suspend fun put(value: Stored)
    @Upsert suspend fun putAll(values: List<Stored>)
    @Query("DELETE FROM Stored WHERE kind = :kind AND id = :id") suspend fun delete(kind: String, id: String)
    @Query("DELETE FROM Stored WHERE kind = :kind") suspend fun deleteKind(kind: String)
    @Query("DELETE FROM Stored") suspend fun clear()
}

@Database(entities = [Stored::class], version = 1)
abstract class ForgeDatabase : RoomDatabase() { abstract fun entries(): StoreDao }

private val Context.preferences by preferencesDataStore("forge_preferences")
private val settingsKey = stringPreferencesKey("settings")
private val studioDraftKey = stringPreferencesKey("studio-draft")
private val editorDraftKey = stringPreferencesKey("editor-draft")
private val chatKey = stringPreferencesKey("assistant-chat")
private val masterKey = stringPreferencesKey("master-draft")
private val appKey = stringPreferencesKey("app-draft")
private const val RESTORE_KIND = "pending-settings"

/** Unreadable settings fall back to defaults instead of blocking the app; the next change rewrites them. */
internal fun readSettings(saved: String?): Settings =
    saved?.let { runCatching { wireJson.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()
private const val RESTORE_ID = "restore"
private const val CLEAR_DRAFT_ID = "clear-studio-draft"

class WorkspaceStore(
    context: Context,
    private val db: ForgeDatabase = Room.databaseBuilder(context, ForgeDatabase::class.java, "promptforge.db").build(),
    private val preferences: DataStore<Preferences> = context.preferences
) {
    private val dao = db.entries()
    private val writes = Mutex()
    private val settings = preferences.data.map { it[settingsKey] }.distinctUntilChanged().map(::readSettings)
    val archive = combine(dao.observe(), settings) { records, settings ->
        val restored = records.firstOrNull { it.kind == RESTORE_KIND && it.id == RESTORE_ID }?.payload
        decode(records, restored?.let(::readSettings) ?: settings)
    }.flowOn(Dispatchers.Default)

    suspend fun readMaster(): MasterSpec? =
        preferences.data.first()[masterKey]?.let { wireJson.decodeFromString<MasterSpec>(it) }

    suspend fun saveMaster(spec: MasterSpec) = writes.withLock {
        preferences.edit { values ->
            if (spec.blank) values.remove(masterKey) else values[masterKey] = wireJson.encodeToString(spec)
        }
    }

    suspend fun readApp(): AppSpec? =
        preferences.data.first()[appKey]?.let { wireJson.decodeFromString<AppSpec>(it) }

    suspend fun saveApp(spec: AppSpec) = writes.withLock {
        preferences.edit { values ->
            if (spec.blank) values.remove(appKey) else values[appKey] = wireJson.encodeToString(spec)
        }
    }

    /** Saves the project and the phase prompts in one transaction, so history never shows half a plan. */
    suspend fun putAll(project: Project, prompts: List<Prompt>) = writes.withLock {
        db.withTransaction {
            dao.put(row("project", project.id, project))
            dao.putAll(prompts.map { row("prompt", it.id, it) })
        }
    }

    suspend fun readChat(): List<ChatTurn> =
        preferences.data.first()[chatKey]?.let { wireJson.decodeFromString<List<ChatTurn>>(it) }.orEmpty()

    suspend fun saveChat(turns: List<ChatTurn>) = writes.withLock {
        preferences.edit { values ->
            if (turns.isEmpty()) values.remove(chatKey)
            else values[chatKey] = wireJson.encodeToString(turns.takeLast(MAX_CHAT_TURNS))
        }
    }

    suspend fun readStudioDraft(): StudioDraft? = writes.withLock {
        finishRestore()
        preferences.data.first()[studioDraftKey]?.let { wireJson.decodeFromString<StudioDraft>(it) }
    }
    suspend fun saveStudioDraft(draft: StudioDraft?) = writes.withLock {
        preferences.edit { values ->
            if (draft == null) values.remove(studioDraftKey)
            else values[studioDraftKey] = wireJson.encodeToString(draft)
        }
    }
    suspend fun readEditorDraft(): EditorRecovery? =
        preferences.data.first()[editorDraftKey]?.let { wireJson.decodeFromString<EditorRecovery>(it) }

    suspend fun saveEditorDraft(draft: EditorRecovery?) = writes.withLock {
        preferences.edit { values ->
            if (draft == null) values.remove(editorDraftKey)
            else values[editorDraftKey] = wireJson.encodeToString(draft)
        }
    }

    private fun decode(records: List<Stored>, settings: Settings): Archive {
        // One unreadable row must not hide the rest of the workspace. The row itself stays in the database.
        fun <T> kind(name: String, read: (String) -> T) =
            records.filter { it.kind == name }.mapNotNull { runCatching { read(it.payload) }.getOrNull() }
        return Archive(
            prompts = kind("prompt") { wireJson.decodeFromString<Prompt>(it) }.sortedByDescending { it.updated },
            templates = kind("template") { wireJson.decodeFromString<Template>(it) },
            projects = kind("project") { wireJson.decodeFromString<Project>(it) }.sortedBy { it.title },
            categories = kind("category") { wireJson.decodeFromString<CustomCategory>(it) }.sortedBy { it.title },
            usage = kind("usage") { wireJson.decodeFromString<UsageRecord>(it) }.sortedByDescending { it.time },
            settings = settings
        )
    }
    suspend fun configure(change: (Settings) -> Settings) = writes.withLock {
        finishRestore()
        preferences.edit { values ->
            values[settingsKey] = wireJson.encodeToString(change(readSettings(values[settingsKey])))
        }
    }
    private inline fun <reified T> row(kind: String, key: String, value: T) =
        Stored(kind, key, wireJson.encodeToString(value))
    private suspend fun save(value: Stored) = writes.withLock { dao.put(value) }
    suspend fun put(prompt: Prompt) = save(row("prompt", prompt.id, prompt))
    suspend fun put(template: Template) = save(row("template", template.id, template))
    suspend fun put(project: Project) = save(row("project", project.id, project))
    suspend fun put(category: CustomCategory) = save(row("category", category.id, category))
    suspend fun put(usage: UsageRecord) = save(row("usage", usage.id, usage))

    suspend fun revisePrompt(base: Prompt, title: String, body: String, format: Format, projectId: String): Prompt =
        writes.withLock {
            val latest = dao.find("prompt", base.id)?.let { wireJson.decodeFromString<Prompt>(it.payload) } ?: base
            val project = projectId.takeIf { it.isNotBlank() && dao.find("project", it) != null }.orEmpty()
            latest.revise(title, body, format, project).also { dao.put(row("prompt", it.id, it)) }
        }

    /** Copies the stored record, not a possibly stale card. Revisions and favorite mark stay with the source. */
    suspend fun duplicate(promptId: String, suffix: String): Prompt? = writes.withLock {
        val entry = dao.find("prompt", promptId) ?: return@withLock null
        val source = wireJson.decodeFromString<Prompt>(entry.payload)
        val now = System.currentTimeMillis()
        source.copy(id = id(), title = source.title.take(120 - suffix.length) + suffix, favorite = false,
            revisions = emptyList(), created = now, updated = now).also { dao.put(row("prompt", it.id, it)) }
    }

    suspend fun toggleFavorite(promptId: String): Prompt? = writes.withLock {
        val entry = dao.find("prompt", promptId) ?: return@withLock null
        val prompt = wireJson.decodeFromString<Prompt>(entry.payload)
        prompt.copy(favorite = !prompt.favorite).also { dao.put(row("prompt", it.id, it)) }
    }

    suspend fun delete(kind: String, key: String) = writes.withLock {
        db.withTransaction {
            if (kind == "project") {
                val coalesced = dao.all().filter { it.kind == "prompt" }
                    .mapNotNull { runCatching { wireJson.decodeFromString<Prompt>(it.payload) }.getOrNull() }
                    .filter { it.projectId == key }.map { row("prompt", it.id, it.copy(projectId = "")) }
                dao.putAll(coalesced)
            }
            dao.delete(kind, key)
        }
    }

    suspend fun restore(archive: Archive, clearStudioDraft: Boolean = false) = writes.withLock {
        val rows = archive.prompts.map { row("prompt", it.id, it) } +
            archive.projects.map { row("project", it.id, it) } +
            archive.templates.map { row("template", it.id, it) } +
            archive.categories.map { row("category", it.id, it) } +
            archive.usage.map { row("usage", it.id, it) } + row(RESTORE_KIND, RESTORE_ID, archive.settings)
        db.withTransaction {
            dao.clear()
            dao.putAll(rows)
            if (clearStudioDraft) dao.put(row(RESTORE_KIND, CLEAR_DRAFT_ID, true))
        }
        finishRestore()
    }

    private suspend fun finishRestore() {
        // Room holds the restored settings until DataStore durably commits them.
        val pending = dao.find(RESTORE_KIND, RESTORE_ID) ?: return
        val clearDraft = dao.find(RESTORE_KIND, CLEAR_DRAFT_ID) != null
        preferences.edit {
            it[settingsKey] = pending.payload
            if (clearDraft) {
                it.remove(studioDraftKey)
                it.remove(editorDraftKey)
                it.remove(chatKey)
                it.remove(masterKey)
                it.remove(appKey)
            }
        }
        dao.deleteKind(RESTORE_KIND)
    }
}

class KeyVault(context: Context, private val alias: String = "app.promptforge.studio.provider.aes") {
    private val directory = File(context.noBackupFilesDir, "provider_credentials")
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun credential(profile: ProviderProfile): AtomicFile {
        require(profile.id.matches(Regex("[a-zA-Z0-9_-]{1,70}")))
        // The same profile ID cannot redeem the credential for a different URL after restore.
        val connection = java.security.MessageDigest.getInstance("SHA-256")
            .digest((profile.id + ":" + profile.baseUrl).toByteArray())
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(directory, connection))
    }

    private fun secret(create: Boolean): SecretKey? {
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null || !create) return existing
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
            generateKey()
        }
    }

    @Synchronized fun put(profile: ProviderProfile, value: String) {
        require(value.isNotBlank() && value.length <= 4096 && value.all { it.code in 32..126 }) { "key_invalid" }
        val target = credential(profile)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret(true))
        cipher.updateAAD(target.baseFile.name.toByteArray())
        val encoded = cipher.iv + cipher.doFinal(value.toByteArray())
        val stream = target.startWrite()
        try {
            stream.write(encoded)
            target.finishWrite(stream)
        } catch (error: IOException) {
            target.failWrite(stream)
            throw error
        }
    }

    @Synchronized fun get(profile: ProviderProfile): String? {
        val source = credential(profile)
        val data = try { source.readFully() } catch (_: java.io.FileNotFoundException) { return null }
        val key = secret(false) ?: error("key_invalid")
        check(data.size in 29..4200) { "key_invalid" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data.copyOfRange(0, 12)))
        cipher.updateAAD(source.baseFile.name.toByteArray())
        return cipher.doFinal(data.copyOfRange(12, data.size)).decodeToString()
    }

    @Synchronized fun delete(profile: ProviderProfile) = credential(profile).delete()
    @Synchronized fun clear() {
        store.deleteEntry(alias)
        directory.listFiles()?.forEach { it.delete() }
    }
}
