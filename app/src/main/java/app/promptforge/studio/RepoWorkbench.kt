package app.promptforge.studio

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

data class RepoState(
    val ready: Boolean = false,
    val draft: RepoDraft = RepoDraft(),
    val map: RepoMap? = null,
    val loading: Boolean = false,
    val loadingIssue: Boolean = false,
    val checking: Boolean = false,
    val error: String? = null,
    /** Epoch second when GitHub's rate limit resets, after a "gh_rate" error. */
    val retryAt: Long? = null,
    val hasToken: Boolean = false
) {
    val selected: List<String> get() = map?.let { draft.selected ?: defaultContext(it, draft.budget) }.orEmpty()
}

/**
 * Repository workflow shared by the Android and Windows apps: reading through [GitHubClient],
 * maps in [RepoStore], the token through the host's key store. No UI and no AI calls here.
 */
class RepoWorkbench(
    private val scope: CoroutineScope,
    private val store: RepoStore,
    private val tokens: TokenStore,
    private val status: (String) -> Unit,
    private val client: (String?) -> GitHubClient = { GitHubClient(it) },
    private val io: CoroutineDispatcher = Dispatchers.IO
) {
    interface TokenStore {
        fun get(): String?
        fun put(token: String)
        fun delete()
    }

    private val state = MutableStateFlow(RepoState())
    val ui = state.asStateFlow()
    private var job: Job? = null
    private var save: Job? = null
    private val checked = mutableSetOf<String>()

    init {
        scope.launch {
            val (draft, map, token) = withContext(io) {
                val draft = runCatching { store.readDraft() }.getOrNull() ?: RepoDraft()
                val map = runCatching { parseRepoRef(draft.input) }.getOrNull()?.let { store.read(it.slug) }
                Triple(draft, map, runCatching { tokens.get() != null }.getOrDefault(false))
            }
            state.update { it.copy(ready = true, draft = draft, map = map, hasToken = token) }
        }
    }

    fun draft(change: (RepoDraft) -> RepoDraft) {
        val before = state.value.draft
        val next = change(before)
        // Another repository: its map, selection and issue do not belong to the new one.
        val sameRepo = runCatching { parseRepoRef(next.input).slug.lowercase() }.getOrNull() ==
            state.value.map?.slug?.lowercase()
        state.update {
            it.copy(draft = if (sameRepo || next.input == before.input) next else next.copy(selected = null, issue = null),
                map = if (sameRepo || next.input == before.input) it.map else null, error = null, retryAt = null)
        }
        if (!state.value.ready) return
        save?.cancel()
        save = scope.launch {
            delay(350)
            val draft = state.value.draft
            withContext(io) { runCatching { store.saveDraft(draft) } }
        }
    }

    fun toggle(path: String) = draft { draft ->
        val current = state.value.selected
        draft.copy(selected = if (path in current) current - path else current + path)
    }

    /** Reads the repository, or reuses the stored map when the branch still points at the same commit. */
    fun load(force: Boolean = false) = launch(loading = true) {
        val ref = parseRepoRef(state.value.draft.input)
        val github = client(withContext(io) { tokens.get() })
        val info = github.repository(ref)
        val branch = ref.ref.ifBlank { info.defaultBranch }
        val sha = github.head(ref, branch)
        val stored = withContext(io) { store.read(info.slug) }
        val map = if (!force && stored != null && stored.sha == sha && stored.branch == branch) {
            status("repo_current"); stored.copy(stale = false)
        } else {
            val snapshot = github.snapshot(info, branch, sha)
            withContext(Dispatchers.Default) { buildRepoMap(snapshot) }.also {
                withContext(io) { store.save(it) }
                status("repo_loaded")
            }
        }
        checked += map.slug.lowercase()
        val draft = state.updateAndGet {
            val keep = it.map?.slug.equals(map.slug, ignoreCase = true) && it.map?.sha == map.sha
            it.copy(map = map, draft = if (keep) it.draft else it.draft.copy(selected = null))
        }.draft
        // The map is on disk now; the draft that points at it must be too, even if the app closes at once.
        save?.cancel()
        withContext(io) { runCatching { store.saveDraft(draft) } }
    }

    /** One request per repository and session: marks the map "stale" when the branch moved on. */
    fun checkStale() {
        val map = state.value.map ?: return
        if (!checked.add(map.slug.lowercase()) || job?.isActive == true) return
        job = scope.launch {
            try {
                val ref = parseRepoRef(state.value.draft.input)
                val sha = client(withContext(io) { tokens.get() }).head(ref, map.branch)
                if (sha != map.sha) state.update { if (it.map?.sha == map.sha) it.copy(map = map.copy(stale = true)) else it }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Offline or limited: the map stays usable; the user can refresh by hand.
            }
        }
    }

    fun fetchIssue() = launch(issue = true) {
        val draft = state.value.draft
        val ref = parseRepoRef(draft.input)
        val number = parseIssueNumber(draft.issueInput)
        val issue = client(withContext(io) { tokens.get() }).issue(ref, number)
        draft { it.copy(issue = issue) }
    }

    fun clearIssue() = draft { it.copy(issue = null, issueInput = "") }

    fun checkAccess() = launch(checking = true) {
        val ref = parseRepoRef(state.value.draft.input)
        client(withContext(io) { tokens.get() }).repository(ref)
        status("repo_access_ok")
    }

    fun saveToken(raw: String) = scope.launch {
        val token = raw.trim()
        if (!token.matches(tokenPattern)) { status("token_invalid"); return@launch }
        try {
            withContext(io) { tokens.put(token) }
            state.update { it.copy(hasToken = true) }
            status("token_saved")
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            status("operation_error")
        }
    }

    fun deleteToken() = scope.launch {
        withContext(io) { runCatching { tokens.delete() } }
        state.update { it.copy(hasToken = false) }
        status("deleted")
    }

    fun cancel() { job?.cancel() }

    /** Called when all local data is erased: maps, draft and token go too. */
    suspend fun erase() {
        job?.cancelAndJoin()
        save?.cancelAndJoin()
        withContext(io) { runCatching { store.clear() }; runCatching { tokens.delete() } }
        checked.clear()
        state.value = RepoState(ready = true)
    }

    private fun launch(loading: Boolean = false, issue: Boolean = false, checking: Boolean = false, block: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            state.update { it.copy(loading = loading, loadingIssue = issue, checking = checking, error = null, retryAt = null) }
            try {
                block()
            } catch (error: CancellationException) {
                status("cancelled")
            } catch (error: GitHubError) {
                state.update { it.copy(error = error.code, retryAt = error.retryAt) }
                status(error.code)
            } catch (error: Exception) {
                val code = error.message?.takeIf { it in errorLabels } ?: "operation_error"
                state.update { it.copy(error = code) }
                status(code)
            } finally {
                state.update { it.copy(loading = false, loadingIssue = false, checking = false) }
            }
        }
    }

    private companion object {
        val tokenPattern = Regex("(github_pat_|ghp_|gho_|ghu_|ghs_)[A-Za-z0-9_]{20,250}")
    }
}
