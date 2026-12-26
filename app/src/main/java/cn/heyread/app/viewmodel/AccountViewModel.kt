package cn.heyread.app.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import cn.heyread.app.data.account.AccountRepository
import cn.heyread.app.data.account.AccountSession
import cn.heyread.app.data.account.AccountSessionExpiredException
import cn.heyread.app.data.account.CloudFolder
import cn.heyread.app.data.account.CY_SCOPE
import cn.heyread.app.data.account.FullArticle
import cn.heyread.app.data.account.QrChallenge
import cn.heyread.app.data.account.QrPollResult
import cn.heyread.app.data.account.RemoteComment
import cn.heyread.app.data.account.SessionStore
import cn.heyread.app.data.model.Source
import cn.heyread.app.data.model.Story
import cn.heyread.app.data.model.libraryKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal fun FullArticle.mergePendingSocialWrites(before: FullArticle?, current: FullArticle?): FullArticle {
    if (before == null || current == null || before === current) return this
    val likeChanged = before.isLiked != current.isLiked || before.likeCount != current.likeCount
    return copy(
        isLiked = if (likeChanged) current.isLiked else isLiked,
        likeCount = if (likeChanged) current.likeCount else likeCount,
        isFavorited = if (before.isFavorited != current.isFavorited) current.isFavorited else isFavorited,
    )
}

internal fun AccountUiState.withArticleSocial(
    key: String, liked: Boolean? = null, count: Int? = null, saved: Boolean? = null,
): AccountUiState {
    val article = fullArticles[key] ?: return this
    return copy(fullArticles = fullArticles + (key to article.copy(
        isLiked = liked ?: article.isLiked,
        likeCount = count ?: article.likeCount,
        isFavorited = saved ?: article.isFavorited,
    )))
}

internal fun Story.managementId(cy: Boolean): String? {
    if (source != Source.HEYBOX || cy != (cyRecord != null)) return null
    val key = if (cy) cyRecord?.commentId else id
    return key?.takeIf { it.matches(Regex("[1-9][0-9]*")) }
}

internal fun Story.canManageFavorite() = managementId(false) != null

internal fun Story.matchesFavorite(query: String) = query.isBlank() ||
    title.contains(query, ignoreCase = true) || excerpt.contains(query, ignoreCase = true) ||
    author.contains(query, ignoreCase = true) || cyRecord?.let {
        it.text.contains(query, true) || it.quotedText.contains(query, true) || it.quotedAuthor.contains(query, true)
    } == true

data class AccountUiState(
    val session: AccountSession? = null,
    val challenge: QrChallenge? = null,
    val message: String = "",
    val loadingQr: Boolean = false,
    val revision: Long = 0,
    val loadingSession: Boolean = true,
    val fullArticles: Map<String, FullArticle> = emptyMap(),
    val articleLoading: Set<String> = emptySet(),
    val articleErrors: Map<String, String> = emptyMap(),
    val folders: List<CloudFolder> = emptyList(),
    val cloudFavorites: List<cn.heyread.app.data.model.Story> = emptyList(),
    val cloudHistory: List<cn.heyread.app.data.model.Story> = emptyList(),
    val cloudFolderId: String? = null,
    val cloudMode: String = "favorites",
    val cloudLoading: Boolean = false,
    val cloudRefreshing: Boolean = false,
    val cloudAppending: Boolean = false,
    val cloudError: String? = null,
    val historyAuthorGeneration: Long = 0,
    val historyAuthorLoadingIds: Set<String> = emptySet(),
    val historyAuthorErrorIds: Set<String> = emptySet(),
    val favoritesHasMore: Boolean = true,
    val historyHasMore: Boolean = true,
    val favoriteQuery: String = "",
    val favoriteOffset: Int = 0,
    val favoriteScanning: Boolean = false,
    val favoriteSelection: Set<String> = emptySet(),
    val favoriteBatchBusy: Boolean = false,
    val folderBusy: Boolean = false,
    val favoriteNotice: String? = null,
    val favoritesPage: Int = 0,
    val historyPage: Int = 0,
    val cloudFavoriteIds: Set<String> = emptySet(),
    val cloudFavoriteBusy: Set<String> = emptySet(),
    val replies: Map<String, List<RemoteComment>> = emptyMap(),
    val replyHasMore: Map<String, Boolean> = emptyMap(),
    val replyLastValue: Map<String, String?> = emptyMap(),
    val replyLoading: Set<String> = emptySet(),
    val replyErrors: Map<String, String> = emptyMap(),
    val commentRefreshing: Set<String> = emptySet(),
)

@HiltViewModel
class AccountViewModel @Inject constructor(
    internal val repository: AccountRepository,
    private val sessionStore: SessionStore,
) : ViewModel() {
    @JvmOverloads
    constructor(
        application: Application,
        repository: AccountRepository = AccountRepository(),
    ) : this(repository, SessionStore(application))
    private val mutableState = MutableStateFlow(AccountUiState())
    val state = mutableState.asStateFlow()
    private var challengeJob: Job? = null
    private var pollingJob: Job? = null
    private var isForeground = false
    @Volatile private var generation = 0L
    private val persistenceMutex = Mutex()
    private val privateJobs = mutableSetOf<Job>()
    private var cloudJob: Job? = null
    @Volatile private var cloudGeneration = 0L
    private val historyAuthorSemaphore = Semaphore(2)
    private val historyAuthorLock = Any()
    private val historyAuthorInFlight = mutableMapOf<String, Long>()
    private val historyAuthorAttemptedIds = mutableSetOf<String>()
    private var nextHistoryAuthorToken = 0L
    private val commentGenerations = mutableMapOf<String, Long>()
    private val commentJobs = mutableMapOf<String, Job>()
    private val replyGenerations = mutableMapOf<String, Long>()
    private val replyJobs = mutableMapOf<String, Job>()

    init {
        viewModelScope.launch {
            val loadGeneration = generation
            val session = withContext(Dispatchers.IO) { sessionStore.load() }
            if (loadGeneration != generation) {
                mutableState.value = mutableState.value.copy(loadingSession = false)
                return@launch
            }
            if (session != null) repository.restoreSession(session.cookieHeader, session.userId)
            mutableState.value = mutableState.value.copy(session = session, loadingSession = false)
        }
    }

    fun startQr() {
        isForeground = true
        val requestGeneration = ++generation
        pollingJob?.cancel()
        challengeJob?.cancel()
        if (mutableState.value.session == null) repository.clearEphemeralCookies()
        mutableState.value =
            mutableState.value.copy(challenge = null, loadingQr = true, message = "正在获取官方二维码…")
        challengeJob =
            viewModelScope.launch {
                runCatching { repository.getQrChallenge() }
                    .onSuccess { challenge ->
                        if (requestGeneration != generation) return@onSuccess
                        mutableState.value =
                            mutableState.value.copy(
                                challenge = challenge,
                                loadingQr = false,
                                message = "请使用小黑盒官方 App 扫码并确认登录。",
                            )
                        if (isForeground) pollUntilDone(challenge, requestGeneration)
                    }
                    .onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        if (requestGeneration != generation) return@onFailure
                        mutableState.value =
                            mutableState.value.copy(
                                challenge = null,
                                loadingQr = false,
                                message =
                                    error.message?.takeUnless { it.contains("Exception") }
                                        ?: "网络暂时不可用，无法获取二维码。",
                            )
                    }
            }
    }

    fun resumeQr() {
        isForeground = true
        val challenge = mutableState.value.challenge ?: return
        if (System.currentTimeMillis() >= challenge.expiresAtMillis) {
            stopPolling()
            mutableState.value =
                mutableState.value.copy(challenge = null, message = "二维码已过期，请重新获取。")
        } else if (pollingJob?.isActive != true) {
            pollUntilDone(challenge, generation)
        }
    }

    fun pauseQr() {
        isForeground = false
        stopPolling()
    }

    fun stopQr() {
        val stoppedGeneration = ++generation
        pauseQr()
        challengeJob?.cancel()
        challengeJob = null
        mutableState.value = mutableState.value.copy(challenge = null, loadingQr = false)
        if (mutableState.value.session == null) {
            repository.clearEphemeralCookies()
            viewModelScope.launch(Dispatchers.IO) {
                persistenceMutex.withLock {
                    if (generation == stoppedGeneration && mutableState.value.session == null)
                        sessionStore.clear()
                }
            }
        }
    }

    fun logout() {
        generation++
        cloudGeneration++
        resetHistoryAuthorRequests(clearAttempts = true)
        pauseQr()
        challengeJob?.cancel()
        cloudJob?.cancel()
        privateJobs.toList().forEach(Job::cancel)
        privateJobs.clear()
        repository.clearEphemeralCookies()
        viewModelScope.launch(Dispatchers.IO) { persistenceMutex.withLock { sessionStore.clear() } }
        mutableState.value =
            AccountUiState(
                message = "已退出登录。本机阅读历史仍保留。",
                revision = mutableState.value.revision + 1,
                loadingSession = false,
            )
    }

    fun loadFullArticle(story: cn.heyread.app.data.model.Story, force: Boolean = false) {
        val snapshot = mutableState.value
        val session = snapshot.session ?: return
        val key = "${story.source}:${story.id}"
        if (!force && (key in snapshot.fullArticles || key in snapshot.articleLoading)) return
        commentJobs[key]?.cancel()
        val commentToken = (commentGenerations[key] ?: 0L) + 1L
        commentGenerations[key] = commentToken
        mutableState.value =
            snapshot.copy(
                articleLoading = snapshot.articleLoading + key,
                commentRefreshing = snapshot.commentRefreshing - key,
                articleErrors = snapshot.articleErrors - key,
            )
        val job = launchPrivate {
            try {
                val article = repository.loadFullArticle(story)
                    .mergePendingSocialWrites(snapshot.fullArticles[key], mutableState.value.fullArticles[key])
                if (
                    !sessionCurrent(snapshot.revision, session.userId) ||
                        commentToken != (commentGenerations[key] ?: 0L)
                )
                    return@launchPrivate
                mutableState.value =
                    mutableState.value.copy(
                        fullArticles = mutableState.value.fullArticles + (key to article),
                        articleLoading = mutableState.value.articleLoading - key,
                        articleErrors = mutableState.value.articleErrors - key,
                        cloudFavoriteIds =
                            when (article.isFavorited) {
                                true -> mutableState.value.cloudFavoriteIds + key
                                false -> mutableState.value.cloudFavoriteIds - key
                                null -> mutableState.value.cloudFavoriteIds
                            },
                    )
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (
                    error is AccountSessionExpiredException &&
                        commentToken == (commentGenerations[key] ?: 0L)
                )
                    expireSession(snapshot.revision)
                else if (
                    sessionCurrent(snapshot.revision, session.userId) &&
                        commentToken == (commentGenerations[key] ?: 0L)
                )
                    mutableState.value =
                        mutableState.value.copy(
                            articleLoading = mutableState.value.articleLoading - key,
                            articleErrors =
                                mutableState.value.articleErrors + (key to safeAccountError(error)),
                        )
            }
        }
        commentJobs[key] = job
    }

    fun loadMoreComments(story: cn.heyread.app.data.model.Story) {
        val snapshot = mutableState.value
        val session = snapshot.session ?: return
        val key = "${story.source}:${story.id}"
        if (snapshot.fullArticles[key] == null) {
            loadFullArticle(story, force = true)
            return
        }
        val article = snapshot.fullArticles[key] ?: return
        if (
            !article.hasMoreComments ||
                key in snapshot.articleLoading ||
                key in snapshot.commentRefreshing
        )
            return
        val token = commentGenerations[key] ?: 0L
        mutableState.value = snapshot.copy(articleLoading = snapshot.articleLoading + key)
        val job = launchPrivate {
            try {
                val page = repository.loadCommentsPage(story, article.page + 1)
                if (
                    !sessionCurrent(snapshot.revision, session.userId) ||
                        token != (commentGenerations[key] ?: 0L)
                )
                    return@launchPrivate
                val current = mutableState.value.fullArticles[key] ?: return@launchPrivate
                val updated =
                    current.copy(
                        comments = (current.comments + page.comments).distinctBy(RemoteComment::id),
                        page = article.page + 1,
                        hasMoreComments = page.hasMore,
                    )
                mutableState.value =
                    mutableState.value.copy(
                        fullArticles = mutableState.value.fullArticles + (key to updated),
                        articleLoading = mutableState.value.articleLoading - key,
                    )
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (
                    error is AccountSessionExpiredException &&
                        token == (commentGenerations[key] ?: 0L)
                )
                    expireSession(snapshot.revision)
                else if (
                    sessionCurrent(snapshot.revision, session.userId) &&
                        token == (commentGenerations[key] ?: 0L)
                )
                    mutableState.value =
                        mutableState.value.copy(
                            articleLoading = mutableState.value.articleLoading - key,
                            articleErrors =
                                mutableState.value.articleErrors + (key to safeAccountError(error)),
                        )
            }
        }
        commentJobs[key] = job
    }

    fun refreshComments(story: cn.heyread.app.data.model.Story) {
        val snapshot = mutableState.value
        val session = snapshot.session ?: return
        val key = "${story.source}:${story.id}"
        if (snapshot.fullArticles[key] == null) {
            loadFullArticle(story, force = true)
            return
        }
        commentJobs[key]?.cancel()
        val token = (commentGenerations[key] ?: 0L) + 1L
        commentGenerations[key] = token
        mutableState.value =
            snapshot.copy(
                articleLoading = snapshot.articleLoading + key,
                commentRefreshing = snapshot.commentRefreshing + key,
                articleErrors = snapshot.articleErrors - key,
            )
        val job = launchPrivate {
            try {
                val page = repository.loadCommentsPage(story, 1)
                if (
                    !sessionCurrent(snapshot.revision, session.userId) ||
                        token != (commentGenerations[key] ?: 0L)
                )
                    return@launchPrivate
                val current = mutableState.value.fullArticles[key] ?: return@launchPrivate
                mutableState.value =
                    mutableState.value.copy(
                        fullArticles =
                            mutableState.value.fullArticles +
                                (key to
                                    current.copy(
                                        comments = page.comments,
                                        page = 1,
                                        hasMoreComments = page.hasMore,
                                    )),
                        articleLoading = mutableState.value.articleLoading - key,
                        commentRefreshing = mutableState.value.commentRefreshing - key,
                        articleErrors = mutableState.value.articleErrors - key,
                    )
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (
                    error is AccountSessionExpiredException &&
                        token == (commentGenerations[key] ?: 0L)
                )
                    expireSession(snapshot.revision)
                else if (
                    sessionCurrent(snapshot.revision, session.userId) &&
                        token == (commentGenerations[key] ?: 0L)
                )
                    mutableState.value =
                        mutableState.value.copy(
                            articleLoading = mutableState.value.articleLoading - key,
                            commentRefreshing = mutableState.value.commentRefreshing - key,
                            articleErrors =
                                mutableState.value.articleErrors + (key to safeAccountError(error)),
                        )
            }
        }
        commentJobs[key] = job
    }

    fun loadReplies(rootCommentId: String, next: Boolean = false) {
        val snapshot = mutableState.value
        val session = snapshot.session ?: return
        if (rootCommentId in snapshot.replyLoading) return
        val cursor = if (next) snapshot.replyLastValue[rootCommentId] else null
        val request = replyGenerations[rootCommentId] ?: 0L
        mutableState.value =
            snapshot.copy(
                replyLoading = snapshot.replyLoading + rootCommentId,
                replyErrors = snapshot.replyErrors - rootCommentId,
            )
        val job = launchPrivate {
            try {
                val page = repository.loadSubComments(rootCommentId, cursor)
                if (
                    !sessionCurrent(snapshot.revision, session.userId) ||
                        request != (replyGenerations[rootCommentId] ?: 0L)
                )
                    return@launchPrivate
                val previous =
                    if (next) mutableState.value.replies[rootCommentId].orEmpty() else emptyList()
                mutableState.value =
                    mutableState.value.copy(
                        replies =
                            mutableState.value.replies +
                                (rootCommentId to
                                    (previous + page.comments).distinctBy(RemoteComment::id)),
                        replyHasMore =
                            mutableState.value.replyHasMore + (rootCommentId to page.hasMore),
                        replyLastValue =
                            mutableState.value.replyLastValue + (rootCommentId to page.lastValue),
                        replyLoading = mutableState.value.replyLoading - rootCommentId,
                        replyErrors = mutableState.value.replyErrors - rootCommentId,
                    )
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (
                    error is AccountSessionExpiredException &&
                        request == (replyGenerations[rootCommentId] ?: 0L)
                )
                    expireSession(snapshot.revision)
                else if (
                    sessionCurrent(snapshot.revision, session.userId) &&
                        request == (replyGenerations[rootCommentId] ?: 0L)
                )
                    mutableState.value =
                        mutableState.value.copy(
                            replyLoading = mutableState.value.replyLoading - rootCommentId,
                            replyErrors =
                                mutableState.value.replyErrors +
                                    (rootCommentId to safeAccountError(error)),
                        )
            }
        }
        replyJobs[rootCommentId] = job
        job.invokeOnCompletion {
            if (replyJobs[rootCommentId] === job) replyJobs.remove(rootCommentId)
        }
    }

    fun refreshReplies(rootCommentId: String) {
        val snapshot = mutableState.value
        val session = snapshot.session ?: return
        val request = (replyGenerations[rootCommentId] ?: 0L) + 1L
        replyGenerations[rootCommentId] = request
        replyJobs[rootCommentId]?.cancel()
        mutableState.value =
            snapshot.copy(
                replyLoading = snapshot.replyLoading + rootCommentId,
                replyErrors = snapshot.replyErrors - rootCommentId,
            )
        val job = launchPrivate {
            try {
                val page = repository.loadSubComments(rootCommentId, null)
                if (
                    !sessionCurrent(snapshot.revision, session.userId) ||
                        request != (replyGenerations[rootCommentId] ?: 0L)
                )
                    return@launchPrivate
                mutableState.value =
                    mutableState.value.copy(
                        replies =
                            mutableState.value.replies +
                                (rootCommentId to page.comments.distinctBy(RemoteComment::id)),
                        replyHasMore =
                            mutableState.value.replyHasMore + (rootCommentId to page.hasMore),
                        replyLastValue =
                            mutableState.value.replyLastValue + (rootCommentId to page.lastValue),
                        replyLoading = mutableState.value.replyLoading - rootCommentId,
                        replyErrors = mutableState.value.replyErrors - rootCommentId,
                    )
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (
                    error is AccountSessionExpiredException &&
                        request == (replyGenerations[rootCommentId] ?: 0L)
                )
                    expireSession(snapshot.revision)
                else if (
                    sessionCurrent(snapshot.revision, session.userId) &&
                        request == (replyGenerations[rootCommentId] ?: 0L)
                )
                    mutableState.value =
                        mutableState.value.copy(
                            replyLoading = mutableState.value.replyLoading - rootCommentId,
                            replyErrors =
                                mutableState.value.replyErrors +
                                    (rootCommentId to safeAccountError(error)),
                        )
            }
        }
        replyJobs[rootCommentId] = job
        job.invokeOnCompletion {
            if (replyJobs[rootCommentId] === job) replyJobs.remove(rootCommentId)
        }
    }

    fun searchFavorites(query: String, readAll: Boolean = false) {
        val current = mutableState.value
        if (current.folderBusy || current.favoriteBatchBusy || current.favoriteSelection.isNotEmpty()) return
        mutableState.value = current.copy(
            favoriteQuery = query.trim().take(120), cloudFavorites = emptyList(),
            favoriteOffset = 0, favoritesPage = 0, favoritesHasMore = true, favoriteNotice = null,
        )
        loadCloudFavorites(readAll = readAll)
    }

    fun stopFavoriteScan() {
        val current = mutableState.value
        if (!current.favoriteScanning) return
        cloudGeneration++
        cloudJob?.cancel()
        mutableState.value = current.copy(
            cloudLoading = false, cloudRefreshing = false, cloudAppending = false,
            favoriteScanning = false, favoritesHasMore = true,
            favoriteNotice = "已停止查找，当前结果不完整，可继续加载。",
        )
    }

    fun loadCloudFavorites(folderId: String? = mutableState.value.cloudFolderId, page: Int = 0,
                           readAll: Boolean = false) {
        val snapshot = mutableState.value
        val session = snapshot.session ?: return
        if (snapshot.folderBusy || snapshot.favoriteBatchBusy || snapshot.favoriteSelection.isNotEmpty()) return
        val scan = readAll || snapshot.favoriteQuery.isNotEmpty()
        val request = ++cloudGeneration
        cloudJob?.cancel()
        resetHistoryAuthorRequests(clearAttempts = true)
        mutableState.value =
            snapshot.copy(
                favoriteScanning = scan, favoriteNotice = null,
                favoriteOffset = if (page == 0) 0 else snapshot.favoriteOffset,
                cloudLoading = true,
                cloudRefreshing = page == 0 && snapshot.cloudFavorites.isNotEmpty(),
                cloudAppending = page > 0,
                cloudError = null,
                cloudMode = "favorites",
                historyAuthorLoadingIds = emptySet(),
                historyAuthorErrorIds = emptySet(),
            )
        cloudJob =
            viewModelScope.launch {
                try {
                    val folders = if (page == 0 && folderId != CY_SCOPE) repository.selectableFolders() else snapshot.folders
                    val results = linkedMapOf<String, Story>()
                    if (page > 0) snapshot.cloudFavorites.forEach { results[it.libraryKey] = it }
                    var offset = if (page == 0) 0 else snapshot.favoriteOffset
                    var index = page
                    var previousIds: List<String>? = null
                    while (true) {
                        if (request != cloudGeneration || !sessionCurrent(snapshot.revision, session.userId)) return@launch
                        val result = repository.favoritePage(folderId, offset)
                        if (request != cloudGeneration || !sessionCurrent(snapshot.revision, session.userId)) return@launch
                        val ids = result.stories.map { it.libraryKey }
                        check(ids.isEmpty() || ids != previousIds) { "收藏分页重复，请刷新后重试。" }
                        previousIds = ids
                        offset += result.rawCount
                        result.stories.filter { it.matchesFavorite(snapshot.favoriteQuery) }
                            .forEach { results[it.libraryKey] = it }
                        val more = result.hasMore && result.rawCount > 0
                        val keepReading = more && (scan || results.isEmpty())
                        val now = mutableState.value
                        mutableState.value = now.copy(
                            folders = folders, cloudFolderId = folderId,
                            cloudFavorites = results.values.toList(),
                            favoritesPage = index, favoriteOffset = offset,
                            favoritesHasMore = more, favoriteScanning = keepReading,
                            cloudFavoriteIds = if (folderId == CY_SCOPE) now.cloudFavoriteIds else now.cloudFavoriteIds + result.stories.map { SocialActionsViewModel.key(it) },
                            cloudLoading = keepReading, cloudRefreshing = false,
                            cloudAppending = false, cloudError = null,
                        )
                        if (!keepReading) break
                        index++
                        delay(150)
                    }
                } catch (error: Exception) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (error is AccountSessionExpiredException) expireSession(snapshot.revision)
                    else if (
                        request == cloudGeneration &&
                            sessionCurrent(snapshot.revision, session.userId)
                    )
                        mutableState.value =
                            mutableState.value.copy(
                                favoriteScanning = false,
                                cloudLoading = false,
                                cloudRefreshing = false,
                                cloudAppending = false,
                                cloudError = safeAccountError(error),
                            )
                }
            }
    }

    suspend fun resolveHistoryAuthors(visibleStoryIds: Set<String>) {
        if (visibleStoryIds.isEmpty()) return
        val snapshot = mutableState.value
        val session = snapshot.session ?: return
        if (snapshot.cloudMode != "history" || snapshot.cloudLoading) return
        val requestGeneration = cloudGeneration
        val visibleStories =
            snapshot.cloudHistory
                .asSequence()
                .filter { it.source == Source.HEYBOX && it.id in visibleStoryIds }
                .filterNot(::hasAuthorName)
                .distinctBy(Story::id)
                .toList()
        val scheduled =
            visibleStories.mapNotNull { story ->
                synchronized(historyAuthorLock) {
                    if (
                        story.id in historyAuthorAttemptedIds ||
                            story.id in historyAuthorInFlight
                    ) {
                        null
                    } else {
                        val token = ++nextHistoryAuthorToken
                        historyAuthorInFlight[story.id] = token
                        story to token
                    }
                }
            }
        if (scheduled.isEmpty()) return
        if (!historyRequestMatches(snapshot, session.userId, requestGeneration)) {
            synchronized(historyAuthorLock) {
                scheduled.forEach { (story, token) ->
                    if (historyAuthorInFlight[story.id] == token) historyAuthorInFlight.remove(story.id)
                }
            }
            return
        }
        val beforeLoading = mutableState.value
        val scheduledForCurrentHistory =
            historyRequestMatches(beforeLoading, snapshot, session.userId, requestGeneration)
        if (scheduledForCurrentHistory)
            mutableState.value =
                beforeLoading.copy(
                    historyAuthorLoadingIds =
                        beforeLoading.historyAuthorLoadingIds + scheduled.map { it.first.id },
                    historyAuthorErrorIds =
                        beforeLoading.historyAuthorErrorIds - scheduled.map { it.first.id }.toSet(),
                )
        if (!scheduledForCurrentHistory) {
            synchronized(historyAuthorLock) {
                scheduled.forEach { (story, token) ->
                    if (historyAuthorInFlight[story.id] == token) historyAuthorInFlight.remove(story.id)
                }
            }
            return
        }

        try {
          coroutineScope {
            scheduled
                .map { (story, token) ->
                    async {
                        var completedForCurrentHistory = false
                        try {
                            historyAuthorSemaphore.withPermit {
                                if (!historyRequestMatches(snapshot, session.userId, requestGeneration))
                                    return@withPermit
                                try {
                                    val profile = repository.loadHistoryAuthor(story, session.userId)
                                    if (!historyRequestMatches(snapshot, session.userId, requestGeneration))
                                        return@withPermit
                                    val current = mutableState.value
                                    val matches =
                                        historyRequestMatches(current, snapshot, session.userId, requestGeneration) &&
                                            current.cloudHistory.any {
                                                it.source == Source.HEYBOX && it.id == story.id
                                            }
                                    if (matches) {
                                        mutableState.value =
                                            current.copy(
                                                cloudHistory =
                                                    current.cloudHistory.map { currentStory ->
                                                        if (
                                                            currentStory.source == Source.HEYBOX &&
                                                                currentStory.id == story.id
                                                        )
                                                            currentStory.copy(
                                                                author = profile.name,
                                                                authorProfile = profile,
                                                            )
                                                        else currentStory
                                                    },
                                                historyAuthorErrorIds = current.historyAuthorErrorIds - story.id,
                                            )
                                    }
                                    completedForCurrentHistory = matches
                                } catch (error: Exception) {
                                    if (error is kotlinx.coroutines.CancellationException) throw error
                                    if (!historyRequestMatches(snapshot, session.userId, requestGeneration))
                                        return@withPermit
                                    val current = mutableState.value
                                    val matches =
                                        historyRequestMatches(current, snapshot, session.userId, requestGeneration) &&
                                            current.cloudHistory.any {
                                                it.source == Source.HEYBOX && it.id == story.id
                                            }
                                    if (matches)
                                        mutableState.value =
                                            current.copy(
                                                historyAuthorErrorIds = current.historyAuthorErrorIds + story.id
                                            )
                                    completedForCurrentHistory = matches
                                }
                            }
                        } finally {
                            val ownsAttempt =
                                synchronized(historyAuthorLock) {
                                    if (historyAuthorInFlight[story.id] == token) {
                                        historyAuthorInFlight.remove(story.id)
                                        if (
                                            completedForCurrentHistory &&
                                                historyRequestMatches(
                                                    mutableState.value,
                                                    snapshot,
                                                    session.userId,
                                                    requestGeneration,
                                                )
                                        )
                                            historyAuthorAttemptedIds.add(story.id)
                                        true
                                    } else false
                                }
                            if (ownsAttempt) {
                                mutableState.update { current ->
                                    if (
                                        historyRequestMatches(
                                            current,
                                            snapshot,
                                            session.userId,
                                            requestGeneration,
                                        )
                                    )
                                        current.copy(
                                            historyAuthorLoadingIds = current.historyAuthorLoadingIds - story.id
                                        )
                                    else current
                                }
                            }
                        }
                    }
                }
                .awaitAll()
          }
        } finally {
          val orphanedIds =
            synchronized(historyAuthorLock) {
              scheduled.mapNotNull { (story, token) ->
                if (historyAuthorInFlight[story.id] == token) {
                  historyAuthorInFlight.remove(story.id)
                  story.id
                } else null
              }.toSet()
            }
          if (orphanedIds.isNotEmpty()) {
            mutableState.update { current ->
              if (historyRequestMatches(current, snapshot, session.userId, requestGeneration))
                current.copy(historyAuthorLoadingIds = current.historyAuthorLoadingIds - orphanedIds)
              else current
            }
          }
        }
    }

    internal suspend fun loadInbox(
        tab: cn.heyread.app.data.account.InboxTab,
        offset: Int,
        revision: Long,
    ): cn.heyread.app.data.account.InboxPage {
        val id = mutableState.value.session?.userId ?: throw kotlinx.coroutines.CancellationException()
        if (!sessionCurrent(revision, id)) throw kotlinx.coroutines.CancellationException()
        try {
            val page = withContext(Dispatchers.IO) { repository.inboxPage(tab, offset) }
            if (!sessionCurrent(revision, id)) throw kotlinx.coroutines.CancellationException()
            return page
        } catch (error: AccountSessionExpiredException) {
            if (sessionCurrent(revision, id)) expireSession(revision)
            throw error
        }
    }

    fun loadCloudHistory(page: Int = 0) {
        if (mutableState.value.folderBusy) return
        val snapshot = mutableState.value
        val session = snapshot.session ?: return
        val request = ++cloudGeneration
        cloudJob?.cancel()
        resetHistoryAuthorRequests(clearAttempts = page == 0)
        mutableState.value =
            snapshot.copy(
                cloudLoading = true,
                cloudRefreshing = page == 0 && snapshot.cloudHistory.isNotEmpty(),
                cloudAppending = page > 0,
                cloudError = null,
                cloudMode = "history",
                favoriteScanning = false, favoriteSelection = emptySet(),
                historyAuthorGeneration = request,
                historyAuthorLoadingIds = emptySet(),
                historyAuthorErrorIds = if (page == 0) emptySet() else snapshot.historyAuthorErrorIds,
            )
        cloudJob =
            viewModelScope.launch {
                try {
                    val result = repository.loadCloudHistory(page)
                    if (
                        request != cloudGeneration ||
                            !sessionCurrent(snapshot.revision, session.userId) ||
                            mutableState.value.cloudMode != "history"
                    )
                        return@launch
                    val previous = if (page == 0) emptyList() else mutableState.value.cloudHistory
                    mutableState.value =
                        mutableState.value.copy(
                            cloudHistory =
                                (previous + result.stories).distinctBy { "${it.source}:${it.id}" },
                            historyPage = page,
                            historyHasMore = result.hasMore,
                            cloudLoading = false,
                            cloudRefreshing = false,
                            cloudAppending = false,
                            cloudError = null,
                        )
                } catch (error: Exception) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (error is AccountSessionExpiredException) expireSession(snapshot.revision)
                    else if (
                        request == cloudGeneration &&
                            sessionCurrent(snapshot.revision, session.userId)
                    )
                        mutableState.value =
                            mutableState.value.copy(
                                cloudLoading = false,
                                cloudRefreshing = false,
                                cloudAppending = false,
                                cloudError = safeAccountError(error),
                            )
                }
            }
    }

    fun updateFolder(folder: CloudFolder?, name: String?) {
        val start = mutableState.value
        val session = start.session ?: return
        if (start.cloudMode != "favorites" || start.folderBusy || start.favoriteBatchBusy ||
            start.favoriteScanning || start.favoriteSelection.isNotEmpty()) return
        if (folder != null && (folder.isDefault || folder !in start.folders)) return
        val title = name?.trim()
        if (title != null && title.isBlank() || folder == null && title == null) return
        val request = ++cloudGeneration
        cloudJob?.cancel()
        mutableState.value = start.copy(folderBusy = true, favoriteNotice = "正在更新收藏夹…",
            cloudLoading = false, cloudRefreshing = false, cloudAppending = false)
        launchPrivate {
            try {
                val folders = when {
                    folder == null -> {
                        val created = repository.createFolder(requireNotNull(title))
                        (start.folders + created).distinctBy { it.id }
                    }
                    title == null -> {
                        repository.deleteFolder(folder)
                        start.folders.filterNot { it.id == folder.id }
                    }
                    else -> {
                        repository.renameFolder(folder, title)
                        start.folders.map { if (it.id == folder.id) it.copy(name = title) else it }
                    }
                }
                if (request != cloudGeneration || !sessionCurrent(start.revision, session.userId)) return@launchPrivate
                mutableState.value = mutableState.value.copy(folderBusy = false, folders = folders,
                    favoriteNotice = when { folder == null -> "已新增收藏夹"; title == null -> "已删除收藏夹"; else -> "已修改名称" })
                if (title == null && folder?.id == start.cloudFolderId) selectAllCloudFavorites()
                else if (start.cloudLoading) loadCloudFavorites()
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (request != cloudGeneration || !sessionCurrent(start.revision, session.userId)) return@launchPrivate
                if (error is AccountSessionExpiredException) expireSession(start.revision)
                else mutableState.value = mutableState.value.copy(folderBusy = false,
                    favoriteNotice = "收藏夹更新未确认，请刷新核实。" + safeAccountError(error))
            }
        }
    }

    fun setFavoriteSelection(ids: Set<String>) {
        val now = mutableState.value
        if (now.folderBusy || now.favoriteBatchBusy || now.cloudMode != "favorites" || now.favoriteScanning) return
        val available = now.cloudFavorites.mapNotNull { it.managementId(now.cloudFolderId == CY_SCOPE) }.toSet()
        mutableState.value = now.copy(favoriteSelection = ids.intersect(available), favoriteNotice = null)
    }

    fun manageFavorites(target: CloudFolder?) {
        val start = mutableState.value
        val session = start.session ?: return
        val cy = start.cloudFolderId == CY_SCOPE
        if (start.folderBusy || (cy && target != null) || start.cloudMode != "favorites" || start.favoriteBatchBusy || start.favoriteScanning) return
        if (target != null && (target !in start.folders || target.id == start.cloudFolderId)) return
        val rows = start.cloudFavorites.mapNotNull { story ->
            story.managementId(cy)?.takeIf { it in start.favoriteSelection }?.let { it to story }
        }.distinctBy { it.first }
        if (rows.isEmpty() || rows.size != start.favoriteSelection.size) return
        cloudGeneration++
        cloudJob?.cancel()
        mutableState.value = start.copy(favoriteBatchBusy = true, cloudLoading = false,
            cloudAppending = false, cloudRefreshing = false, favoriteNotice = "正在处理 0 / " + rows.size)
        launchPrivate {
            var done = 0
            try {
                for ((selectionId, story) in rows) {
                    if (!sessionCurrent(start.revision, session.userId)) return@launchPrivate
                    if (cy) repository.cancelCy(selectionId)
                    else if (target == null) repository.setCloudFavorite(story, false)
                    else repository.moveFavorite(story, target.id)
                    if (!sessionCurrent(start.revision, session.userId)) return@launchPrivate
                    if (!cy && target == null) noteCloudFavorite(story, false)
                    done++
                    val now = mutableState.value
                    val remove = target == null || start.cloudFolderId != null
                    mutableState.value = now.copy(
                        cloudFavorites = if (remove) now.cloudFavorites.filterNot { it.managementId(cy) == selectionId } else now.cloudFavorites,
                        favoriteOffset = (now.favoriteOffset - if (remove) 1 else 0).coerceAtLeast(0),
                        favoriteSelection = now.favoriteSelection - selectionId,
                        favoriteNotice = "正在处理 " + done + " / " + rows.size,
                    )
                }
                mutableState.value = mutableState.value.copy(favoriteBatchBusy = false,
                    favoriteNotice = if (cy) "已取消 $done 条 CY" else if (target == null) "已取消收藏 " + done + " 篇" else "已移动 " + done + " 篇至「" + target.name + "」")
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (!sessionCurrent(start.revision, session.userId)) return@launchPrivate
                if (error is AccountSessionExpiredException) expireSession(start.revision)
                else mutableState.value = mutableState.value.copy(favoriteBatchBusy = false,
                    favoriteNotice = "已完成 " + done + " / " + rows.size + "，其余未确认，已停止。请先刷新核实。")
            }
        }
    }

    fun selectCloudFolder(folder: CloudFolder) {
        if (mutableState.value.favoriteBatchBusy || mutableState.value.folderBusy) return
        mutableState.value =
            mutableState.value.copy(
                cloudFolderId = folder.id,
                favoriteQuery = "", favoriteSelection = emptySet(), favoriteOffset = 0,
                cloudFavorites = emptyList(),
                favoritesPage = 0,
                favoritesHasMore = true,
            )
        loadCloudFavorites(folder.id)
    }

    fun selectAllCloudFavorites() {
        if (mutableState.value.favoriteBatchBusy || mutableState.value.folderBusy) return
        mutableState.value =
            mutableState.value.copy(
                cloudFolderId = null,
                favoriteQuery = "", favoriteSelection = emptySet(), favoriteOffset = 0,
                cloudFavorites = emptyList(),
                favoritesPage = 0,
                favoritesHasMore = true,
            )
        loadCloudFavorites(null)
    }

    fun loadMoreCloud() {
        val current = mutableState.value
        if (current.cloudLoading) return
        if (current.cloudMode == "history") {
            if (current.historyHasMore) loadCloudHistory(current.historyPage + 1)
        } else if (current.favoritesHasMore) {
            loadCloudFavorites(current.cloudFolderId, current.favoritesPage + 1)
        }
    }

    fun refreshCloud() {
        val current = mutableState.value
        if (current.cloudMode == "history") loadCloudHistory(0)
        else loadCloudFavorites(current.cloudFolderId, 0)
    }

    fun noteArticleLike(story: cn.heyread.app.data.model.Story, liked: Boolean, count: Int?) {
        mutableState.value = mutableState.value.withArticleSocial(
            SocialActionsViewModel.key(story), liked = liked, count = count,
        )
    }

    fun noteCloudFavorite(story: cn.heyread.app.data.model.Story, saved: Boolean) {
        val key = "${story.source}:${story.id}"
        mutableState.value =
            mutableState.value.withArticleSocial(key, saved = saved).copy(
                cloudFavoriteIds =
                    if (saved) mutableState.value.cloudFavoriteIds + key
                    else mutableState.value.cloudFavoriteIds - key,
                cloudFavorites =
                    if (mutableState.value.cloudFolderId == CY_SCOPE) mutableState.value.cloudFavorites
                    else if (saved && (mutableState.value.cloudFolderId != null || mutableState.value.favoriteQuery.isNotEmpty()))
                        mutableState.value.cloudFavorites
                    else if (saved)
                        (mutableState.value.cloudFavorites + story).distinctBy {
                            "${it.source}:${it.id}"
                        }
                    else
                        mutableState.value.cloudFavorites.filterNot {
                            it.source == story.source && it.id == story.id
                        },
            )
    }

    fun handleSessionExpired() {
        viewModelScope.launch { expireSession(mutableState.value.revision) }
    }

    private fun launchPrivate(action: suspend () -> Unit): Job {
        val job = viewModelScope.launch { action() }
        privateJobs += job
        job.invokeOnCompletion { privateJobs.remove(job) }
        return job
    }

    private fun sessionCurrent(revision: Long, userId: String) =
        mutableState.value.revision == revision && mutableState.value.session?.userId == userId

    private fun hasAuthorName(story: Story): Boolean {
        fun valid(value: String?) =
            value?.trim()?.takeIf {
                it.isNotBlank() && it.lowercase() !in setOf("null", "undefined", "作者未公开")
            } != null
        return valid(story.authorProfile?.name) || valid(story.author)
    }

    private fun historyRequestMatches(
        snapshot: AccountUiState,
        expectedUserId: String,
        requestGeneration: Long,
    ): Boolean = historyRequestMatches(mutableState.value, snapshot, expectedUserId, requestGeneration)

    private fun historyRequestMatches(
        current: AccountUiState,
        snapshot: AccountUiState,
        expectedUserId: String,
        requestGeneration: Long,
    ): Boolean =
        cloudGeneration == requestGeneration &&
            current.revision == snapshot.revision &&
            current.session?.userId == expectedUserId &&
            current.cloudMode == "history" &&
            !current.cloudLoading

    private fun resetHistoryAuthorRequests(clearAttempts: Boolean) {
        synchronized(historyAuthorLock) {
            historyAuthorInFlight.clear()
            if (clearAttempts) historyAuthorAttemptedIds.clear()
        }
        mutableState.update { current ->
            current.copy(
                historyAuthorLoadingIds = emptySet(),
                historyAuthorErrorIds =
                    if (clearAttempts) emptySet() else current.historyAuthorErrorIds,
            )
        }
    }

    private suspend fun expireSession(revision: Long) {
        if (mutableState.value.revision != revision) return
        cloudGeneration++
        resetHistoryAuthorRequests(clearAttempts = true)
        cloudJob?.cancel()
        persistenceMutex.withLock { withContext(Dispatchers.IO) { sessionStore.clear() } }
        repository.clearEphemeralCookies()
        mutableState.value =
            AccountUiState(
                message = "小黑盒登录已失效，请重新扫码。",
                revision = revision + 1,
                loadingSession = false,
            )
        privateJobs.toList().forEach(Job::cancel)
        privateJobs.clear()
    }

    private fun safeAccountError(error: Throwable): String =
        when (error) {
            is java.net.SocketTimeoutException -> "请求超时，请稍后重试。"
            is java.net.UnknownHostException,
            is java.io.IOException -> "网络暂时不可用，请检查连接后重试。"
            else ->
                error.message?.take(100)?.takeUnless { it.contains("Exception") } ?: "账号内容暂时无法读取。"
        }

    private fun pollUntilDone(challenge: QrChallenge, requestGeneration: Long) {
        pollingJob?.cancel()
        pollingJob =
            viewModelScope.launch {
                while (
                    isForeground &&
                        requestGeneration == generation &&
                        mutableState.value.challenge == challenge
                ) {
                    if (System.currentTimeMillis() >= challenge.expiresAtMillis) {
                        mutableState.value =
                            mutableState.value.copy(challenge = null, message = "二维码已过期，请重新获取。")
                        repository.clearEphemeralCookies()
                        break
                    }
                    val result =
                        try {
                            repository.poll(challenge)
                        } catch (error: Exception) {
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            mutableState.value = mutableState.value.copy(message = "网络波动，正在重试扫码状态…")
                            QrPollResult.Waiting
                        }
                    when (result) {
                        QrPollResult.Waiting ->
                            mutableState.value = mutableState.value.copy(message = "等待扫码…")
                        QrPollResult.Ready ->
                            mutableState.value =
                                mutableState.value.copy(message = "已扫码，请在小黑盒 App 确认。")
                        QrPollResult.Cancelled -> {
                            mutableState.value =
                                mutableState.value.copy(
                                    challenge = null,
                                    message = "登录已取消，请重新获取二维码。",
                                )
                            repository.clearEphemeralCookies()
                            break
                        }
                        is QrPollResult.Rejected -> {
                            mutableState.value =
                                mutableState.value.copy(challenge = null, message = result.message)
                            repository.clearEphemeralCookies()
                            break
                        }
                        is QrPollResult.LoggedIn -> {
                            try {
                                val committed =
                                    withContext(NonCancellable + Dispatchers.IO) {
                                        persistenceMutex.withLock {
                                            if (
                                                requestGeneration != generation ||
                                                    mutableState.value.challenge != challenge ||
                                                    !isForeground
                                            ) {
                                                false
                                            } else {
                                                sessionStore.save(result.session)
                                                if (
                                                    requestGeneration != generation ||
                                                        mutableState.value.challenge != challenge ||
                                                        !isForeground
                                                ) {
                                                    sessionStore.clear()
                                                    false
                                                } else true
                                            }
                                        }
                                    }
                                if (
                                    !committed ||
                                        requestGeneration != generation ||
                                        mutableState.value.challenge != challenge ||
                                        !isForeground
                                )
                                    break
                                privateJobs.toList().forEach(Job::cancel)
                                privateJobs.clear()
                                repository.activateSession(result.session)
                                mutableState.value =
                                    AccountUiState(
                                        session = result.session,
                                        message = "已登录小黑盒账号。",
                                        revision = mutableState.value.revision + 1,
                                        loadingSession = false,
                                    )
                            } catch (error: Exception) {
                                if (error is kotlinx.coroutines.CancellationException) throw error
                                repository.clearEphemeralCookies()
                                mutableState.value =
                                    mutableState.value.copy(
                                        challenge = null,
                                        message = "系统安全存储不可用，未保存账号会话。",
                                    )
                            }
                            break
                        }
                    }
                    delay(2_000L)
                }
            }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }
}
