package com.meadow.tools.data

import com.meadow.tools.domain.BankMatch
import com.meadow.tools.domain.BankSnapshot
import com.meadow.tools.domain.CourseChunkHit
import com.meadow.tools.domain.CourseSnapshot
import com.meadow.tools.domain.EngineTuning
import com.meadow.tools.domain.ScreenQuestion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class IndexInfo(
    val bankQuestions: Int = 0,
    val courseChunks: Int = 0,
    val version: Long = -1,
    val ready: Boolean = false
)

/** Owns the immutable search snapshots and rebuilds them when Db.contentVersion changes. */
class SearchService(
    private val db: Db,
    scope: CoroutineScope
) {
    private val mutex = Mutex()
    @Volatile private var bankSnapshot = BankSnapshot(emptyList())
    @Volatile private var courseSnapshot = CourseSnapshot(emptyList())
    @Volatile private var loadedVersion = -1L
    private val _info = MutableStateFlow(IndexInfo())
    val info: StateFlow<IndexInfo> = _info

    init {
        scope.launch(Dispatchers.IO) { refreshIfNeeded() }
    }

    suspend fun refreshIfNeeded(force: Boolean = false) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val version = db.contentVersion()
                if (!force && version == loadedVersion) return@withLock
                val bankIds = db.listLibs("bank").filter { it.enabled }.map { it.id }
                val courseIds = db.listLibs("book").filter { it.enabled }.map { it.id }
                val questions = db.loadQuestions(bankIds)
                val chunks = db.loadChunks(courseIds)
                bankSnapshot = BankSnapshot(questions)
                courseSnapshot = CourseSnapshot(chunks)
                loadedVersion = version
                _info.value = IndexInfo(
                    bankQuestions = questions.size,
                    courseChunks = chunks.size,
                    version = version,
                    ready = true
                )
            }
        }
    }

    fun matchBank(question: ScreenQuestion): BankMatch? =
        bankSnapshot.match(
            rawStem = question.stem,
            fullText = question.fullText,
            screenOptions = question.options,
            matchText = question.matchText,
            rawOcr = question.rawOcr
        )

    fun searchCourse(question: ScreenQuestion, topK: Int = EngineTuning.COURSE_TOP_K): List<CourseChunkHit> {
        val query = question.stem.ifBlank { question.fullText }
        return courseSnapshot.search(query, topK)
    }
}
