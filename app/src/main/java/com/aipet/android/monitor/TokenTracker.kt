package com.aipet.android.monitor

import com.aipet.android.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class TokenUsage(
    val promptTokens: Long = 0L,
    val completionTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val cacheHitTokens: Long = 0L,
    val reasoningTokens: Long = 0L
) {
    val hasAny: Boolean
        get() = totalTokens > 0L || promptTokens > 0L || completionTokens > 0L

    operator fun plus(other: TokenUsage): TokenUsage {
        val p = promptTokens + other.promptTokens
        val c = completionTokens + other.completionTokens
        val t = if (other.totalTokens > 0L) {
            totalTokens + other.totalTokens
        } else {
            totalTokens + other.promptTokens + other.completionTokens
        }
        return TokenUsage(
            promptTokens = p,
            completionTokens = c,
            totalTokens = t,
            cacheHitTokens = cacheHitTokens + other.cacheHitTokens,
            reasoningTokens = reasoningTokens + other.reasoningTokens
        )
    }
}

data class PersistedDailyTokens(
    val date: String = "",
    val promptTokens: Long = 0L,
    val completionTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val cacheHitTokens: Long = 0L,
    val reasoningTokens: Long = 0L,
    val requests: Int = 0
) {
    fun toUsage(): TokenUsage = TokenUsage(
        promptTokens = promptTokens,
        completionTokens = completionTokens,
        totalTokens = totalTokens,
        cacheHitTokens = cacheHitTokens,
        reasoningTokens = reasoningTokens
    )
}

data class TokenStatsSnapshot(
    val session: TokenUsage = TokenUsage(),
    val sessionRequests: Int = 0,
    val today: TokenUsage = TokenUsage(),
    val todayRequests: Int = 0,
    val todayDate: String = LocalDate.now().toString()
)

/**
 * Token 统计管理器：
 * - 本次会话驻留内存；
 * - 今日累计按本地日期 YYYY-MM-DD 持久化在 DataStore，跨 0 点自动归零。
 */
class TokenTracker(private val settingsRepository: SettingsRepository) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _stats = MutableStateFlow(
        TokenStatsSnapshot(todayDate = currentLocalDate())
    )
    val stats: StateFlow<TokenStatsSnapshot> = _stats.asStateFlow()

    init {
        scope.launch {
            settingsRepository.dailyTokensFlow.collect { persisted ->
                val todayStr = currentLocalDate()
                if (persisted.date == todayStr) {
                    _stats.update { cur ->
                        cur.copy(
                            today = persisted.toUsage(),
                            todayRequests = persisted.requests,
                            todayDate = todayStr
                        )
                    }
                } else {
                    // Date rolled over midnight or never initialized
                    _stats.update { cur ->
                        cur.copy(
                            today = TokenUsage(),
                            todayRequests = 0,
                            todayDate = todayStr
                        )
                    }
                    if (persisted.date.isNotEmpty()) {
                        settingsRepository.saveDailyTokens(
                            PersistedDailyTokens(date = todayStr)
                        )
                    }
                }
            }
        }
    }

    fun currentLocalDate(): String = LocalDate.now().toString()

    fun ensureDateFresh() {
        val todayStr = currentLocalDate()
        val cur = _stats.value
        if (cur.todayDate != todayStr) {
            _stats.update {
                it.copy(
                    today = TokenUsage(),
                    todayRequests = 0,
                    todayDate = todayStr
                )
            }
            scope.launch {
                settingsRepository.saveDailyTokens(PersistedDailyTokens(date = todayStr))
            }
        }
    }

    fun recordUsage(usage: TokenUsage) {
        val todayStr = currentLocalDate()
        val normalized = if (usage.totalTokens <= 0L && (usage.promptTokens > 0L || usage.completionTokens > 0L)) {
            usage.copy(totalTokens = usage.promptTokens + usage.completionTokens)
        } else {
            usage
        }

        var nextDailyToPersist: PersistedDailyTokens? = null
        _stats.update { cur ->
            val baseToday = if (cur.todayDate == todayStr) cur.today else TokenUsage()
            val baseTodayReq = if (cur.todayDate == todayStr) cur.todayRequests else 0
            val newSession = cur.session + normalized
            val newToday = baseToday + normalized
            val newTodayReq = baseTodayReq + 1

            nextDailyToPersist = PersistedDailyTokens(
                date = todayStr,
                promptTokens = newToday.promptTokens,
                completionTokens = newToday.completionTokens,
                totalTokens = newToday.totalTokens,
                cacheHitTokens = newToday.cacheHitTokens,
                reasoningTokens = newToday.reasoningTokens,
                requests = newTodayReq
            )

            cur.copy(
                session = newSession,
                sessionRequests = cur.sessionRequests + 1,
                today = newToday,
                todayRequests = newTodayReq,
                todayDate = todayStr
            )
        }

        nextDailyToPersist?.let { persisted ->
            scope.launch {
                settingsRepository.saveDailyTokens(persisted)
            }
        }
    }

    fun resetAll() {
        val todayStr = currentLocalDate()
        _stats.value = TokenStatsSnapshot(todayDate = todayStr)
        scope.launch {
            settingsRepository.saveDailyTokens(PersistedDailyTokens(date = todayStr))
        }
        AppLogger.i("已重置本次会话与今日累计 Token 消耗统计")
    }
}
