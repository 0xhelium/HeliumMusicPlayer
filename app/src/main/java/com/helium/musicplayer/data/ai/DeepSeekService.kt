package com.helium.musicplayer.data.ai

import com.helium.musicplayer.core.model.LyricLine
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.ListeningStatsSummary
import com.helium.musicplayer.data.db.PlayHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class AiTrackPick(
    val track: Track,
    val reason: String
)

data class AiGeneratedPlaylist(
    val title: String,
    val description: String,
    val moodTag: String,
    val picks: List<AiTrackPick>,
    val candidatePoolSize: Int,
    val scenePrompt: String? = null
)

data class AiListeningInsight(
    val personaTag: String,
    val summary: String,
    val windowDays: Int
)

data class AiDiagnosticEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val task: String,
    val model: String,
    val endpoint: String,
    val success: Boolean,
    val httpCode: Int? = null,
    val finishReason: String? = null,
    val promptChars: Int = 0,
    val itemCount: Int = 0,
    val summary: String,
    val rawSnippet: String = ""
) {
    fun formatText(): String {
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
        return buildString {
            append("[$timeStr] ${if (success) "OK" else "ERR"} · $task")
            append(" | model=$model")
            if (httpCode != null) append(" | HTTP $httpCode")
            if (!finishReason.isNullOrBlank()) append(" | finish=$finishReason")
            if (itemCount > 0) append(" | tracks=$itemCount")
            if (promptChars > 0) append(" | prompt=${promptChars}c")
            appendLine()
            appendLine("endpoint: $endpoint")
            appendLine("result: $summary")
            if (rawSnippet.isNotBlank()) {
                appendLine("raw: ${rawSnippet.take(1200)}")
            }
        }.trim()
    }
}

class DeepSeekService(baseHttpClient: OkHttpClient) {

    private val httpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = false
    }

    private data class CompletionResult(
        val content: String,
        val reasoningContent: String?,
        val finishReason: String?,
        val httpCode: Int,
        val endpoint: String
    )

    @Serializable
    private data class ChatMessage(
        val role: String,
        val content: String? = null,
        val reasoning_content: String? = null
    )

    @Serializable
    private data class ResponseFormat(
        val type: String
    )

    @Serializable
    private data class ChatCompletionRequest(
        val model: String,
        val messages: List<ChatMessage>,
        val temperature: Double? = null,
        val max_tokens: Int? = null,
        val response_format: ResponseFormat? = null
    )

    @Serializable
    private data class ChatCompletionChoice(
        val message: ChatMessage? = null,
        val finish_reason: String? = null
    )

    @Serializable
    private data class ApiErrorDetail(
        val message: String? = null,
        val type: String? = null
    )

    @Serializable
    private data class ChatCompletionResponse(
        val choices: List<ChatCompletionChoice> = emptyList(),
        val error: ApiErrorDetail? = null
    )

    @Serializable
    private data class InsightPayloadDto(
        val personaTag: String? = "音乐漫游者",
        val summary: String? = ""
    )

    @Serializable
    private data class LyricTranslationItemDto(
        val i: Int,
        val zh: String? = ""
    )

    @Serializable
    private data class LyricTranslationPayloadDto(
        val lines: List<LyricTranslationItemDto> = emptyList()
    )

    suspend fun testConnection(
        apiKey: String,
        baseUrl: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "请先填写 DeepSeek API Key" }
            val cleanModel = model.trim().ifBlank { "deepseek-chat" }
            val res = sendChatCompletion(
                task = "连接测试",
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = cleanModel,
                systemPrompt = "You are a connectivity checker.",
                userPrompt = "Reply with OK",
                maxTokens = 32,
                requireJson = false
            )
            "连接成功（$cleanModel）：${res.content.trim().take(24).ifBlank { "OK" }}"
        }
    }

    suspend fun generatePlaylist(
        apiKey: String,
        baseUrl: String,
        model: String,
        tracks: List<Track>,
        starredTracks: List<Track>,
        history: List<PlayHistoryEntity>,
        scenePrompt: String? = null,
        targetCount: Int = 25,
        candidateLimit: Int = 450
    ): Result<AiGeneratedPlaylist> = withContext(Dispatchers.IO) {
        val cleanModel = model.trim().ifBlank { "deepseek-chat" }
        val endpoint = resolveChatCompletionsUrl(baseUrl)
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "请先在「设置 → AI 智能歌单 (DeepSeek)」中填写 API Key" }

            val candidates = buildCandidatePool(
                tracks = tracks,
                starredTracks = starredTracks,
                history = history,
                maxCandidates = candidateLimit.coerceIn(100, 500)
            )
            require(candidates.isNotEmpty()) { "当前曲库为空，请先加载本地或远程音乐源" }

            val desiredCount = targetCount.coerceIn(1, minOf(50, candidates.size))
            val profileText = buildListeningProfileSummary(candidates, history)
            val catalogLines = formatCandidateCatalog(candidates, history)
            val scene = scenePrompt?.trim().orEmpty()

            val systemPrompt = """
                你是专业的私人音乐策展人。用户拥有自己的私人音乐库（Navidrome/本地）。
                你的任务是根据用户的听歌画像${if (scene.isNotEmpty()) "和指定的场景需求" else ""}，严格从下方【曲库候选列表】中挑选 $desiredCount 首最契合、流畅且有惊喜感的歌曲组成一张歌单。
                规则：
                1. 只能挑选候选列表中存在的整数编号 idx（从 1 到 ${candidates.size}），严禁编造列表之外的歌曲，严禁重复 idx。
                2. 兼顾「常听熟悉感」与「同审美延伸发现」（不要全选同一位歌手的歌，控制单歌手占比）。
                3. 只输出纯 JSON 对象（不要任何 Markdown 代码块或额外解释），格式如下：
                   {
                     "title": "简短中文歌单标题（不超过14字）",
                     "description": "1~2句贴合氛围的歌单简介",
                     "moodTag": "2~4字氛围标签",
                     "picks": [
                       { "idx": 1, "reason": "一句话理由（不超过18字）" }
                     ]
                   }
            """.trimIndent()

            val userPrompt = buildString {
                appendLine("【用户听歌画像】")
                appendLine(profileText)
                if (scene.isNotEmpty()) {
                    appendLine()
                    appendLine("【用户指定场景/要求】")
                    appendLine(scene)
                } else {
                    appendLine()
                    appendLine("【任务】")
                    appendLine("请结合我平时的常听习惯与收藏偏好，挑选 $desiredCount 首耐听且有层次感的歌，帮我生成一张专属日常歌单。")
                }
                appendLine()
                appendLine("【曲库候选列表（共 ${candidates.size} 首，请仅从这些编号中选出 $desiredCount 首）】")
                append(catalogLines)
            }

            val comp = sendChatCompletion(
                task = "AI智能歌单(${candidates.size}首)",
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = cleanModel,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 4096,
                requireJson = true,
                itemCount = candidates.size
            )

            val parsed = try {
                parsePlaylistResponse(
                    rawJson = comp.content,
                    candidates = candidates,
                    scenePrompt = scene.takeIf { it.isNotEmpty() }
                )
            } catch (e: Exception) {
                recordLog(
                    AiDiagnosticEntry(
                        task = "AI智能歌单解析(${candidates.size}首)",
                        model = cleanModel,
                        endpoint = comp.endpoint,
                        success = false,
                        httpCode = comp.httpCode,
                        finishReason = comp.finishReason,
                        promptChars = systemPrompt.length + userPrompt.length,
                        itemCount = candidates.size,
                        summary = "JSON解析失败: ${e.message}",
                        rawSnippet = comp.content
                    )
                )
                throw IOException("解析 AI 返回结果失败（可点下方「查看诊断日志」排查）：${e.message}", e)
            }

            recordLog(
                AiDiagnosticEntry(
                    task = "AI智能歌单(${candidates.size}首)",
                    model = cleanModel,
                    endpoint = comp.endpoint,
                    success = true,
                    httpCode = comp.httpCode,
                    finishReason = comp.finishReason,
                    promptChars = systemPrompt.length + userPrompt.length,
                    itemCount = candidates.size,
                    summary = "成功生成「${parsed.title}」(${parsed.picks.size}首)"
                )
            )
            parsed
        }.onFailure { err ->
            if (err !is IOException || err.message?.contains("查看诊断日志") != true) {
                recordLog(
                    AiDiagnosticEntry(
                        task = "AI智能歌单",
                        model = cleanModel,
                        endpoint = endpoint,
                        success = false,
                        summary = err.message ?: err.javaClass.simpleName
                    )
                )
            }
        }
    }

    suspend fun generateListeningInsight(
        apiKey: String,
        baseUrl: String,
        model: String,
        stats: ListeningStatsSummary,
        tracks: List<Track>,
        history: List<PlayHistoryEntity>
    ): Result<AiListeningInsight> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "请先在设置中填写 DeepSeek API Key" }

            val profile = buildListeningProfileSummary(tracks, history)
            val systemPrompt = """
                你是一位懂音乐、表达克制又有温度的乐评人。
                请根据用户近 ${stats.windowDays} 天的听歌数据与常听画像，给出简短的听歌口味点评。
                必须严格输出 JSON：
                {
                  "personaTag": "4~8字听歌人格标签（如：深夜旋律收藏家）",
                  "summary": "2~3句自然克制、有洞察力的中文点评，不要用夸张感叹号"
                }
            """.trimIndent()

            val userPrompt = buildString {
                appendLine("统计周期：近 ${stats.windowDays} 天")
                appendLine("播放次数：${stats.totalPlays} 次，总时长：${"%.1f".format(stats.totalHours)} 小时")
                appendLine("涉及歌手：${stats.uniqueArtists} 位，专辑：${stats.uniqueAlbums} 张，收藏：${stats.starredCount} 首，连续听歌：${stats.streakDays} 天")
                appendLine("时段特征：${stats.peakInsight}")
                appendLine()
                appendLine("常听画像：")
                appendLine(profile)
            }

            val comp = sendChatCompletion(
                task = "听歌点评",
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = model.trim().ifBlank { "deepseek-chat" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 600,
                requireJson = true
            )

            val cleaned = extractJsonObject(comp.content)
            val dto = json.decodeFromString(InsightPayloadDto.serializer(), cleaned)
            AiListeningInsight(
                personaTag = dto.personaTag.orEmpty().ifBlank { "音乐漫游者" },
                summary = dto.summary.orEmpty().ifBlank { "你的听歌口味兼具耐听与探索感。" },
                windowDays = stats.windowDays
            )
        }
    }

    suspend fun refinePlaylist(
        apiKey: String,
        baseUrl: String,
        model: String,
        currentPlaylist: AiGeneratedPlaylist,
        refinementInstruction: String,
        tracks: List<Track>,
        starredTracks: List<Track>,
        history: List<PlayHistoryEntity>,
        candidateLimit: Int = 450
    ): Result<AiGeneratedPlaylist> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "请先配置 DeepSeek API Key" }
            val instruction = refinementInstruction.trim()
            require(instruction.isNotBlank()) { "请输入微调需求" }

            val basePool = buildCandidatePool(
                tracks = tracks,
                starredTracks = starredTracks,
                history = history,
                maxCandidates = candidateLimit.coerceIn(100, 500)
            )
            val merged = LinkedHashMap<String, Track>()
            currentPlaylist.picks.forEach { merged[it.track.id] = it.track }
            basePool.forEach { merged.putIfAbsent(it.id, it) }
            val candidates = merged.values.take(candidateLimit.coerceIn(100, 500))
            val indexById = candidates.mapIndexed { idx, t -> t.id to (idx + 1) }.toMap()

            val currentSummary = currentPlaylist.picks.mapNotNull { pick ->
                val idx = indexById[pick.track.id] ?: return@mapNotNull null
                "[$idx] ${pick.track.title} - ${pick.track.artist}"
            }.joinToString("\n")

            val targetCount = currentPlaylist.picks.size.coerceIn(1, minOf(45, candidates.size))
            val catalogLines = formatCandidateCatalog(candidates, history)

            val systemPrompt = """
                你是私人音乐策展人。用户对刚刚生成的歌单提出了【增量微调意见】。
                请保留符合用户要求的原曲目，替换掉不符合微调要求的曲目，严格从【曲库候选列表】中输出调整后的 $targetCount 首歌曲。
                规则：只能使用候选列表里存在的整数编号 idx（1..${candidates.size}），不重复，只输出纯 JSON：
                {
                  "title": "微调后的简短中文标题（不超过14字）",
                  "description": "1~2句贴合微调后的简介",
                  "moodTag": "2~4字氛围标签",
                  "picks": [ { "idx": 1, "reason": "一句话推荐理由（不超过18字）" } ]
                }
            """.trimIndent()

            val userPrompt = buildString {
                appendLine("【当前歌单：${currentPlaylist.title}】")
                appendLine(currentSummary)
                appendLine()
                appendLine("【用户的微调指令】")
                appendLine(instruction)
                appendLine()
                appendLine("【完整曲库候选列表（共 ${candidates.size} 首）】")
                append(catalogLines)
            }

            val comp = sendChatCompletion(
                task = "歌单微调(${candidates.size}首)",
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = model.trim().ifBlank { "deepseek-chat" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 4096,
                requireJson = true,
                itemCount = candidates.size
            )
            parsePlaylistResponse(
                rawJson = comp.content,
                candidates = candidates,
                scenePrompt = instruction
            )
        }
    }

    suspend fun translateSyncedLyrics(
        apiKey: String,
        baseUrl: String,
        model: String,
        title: String,
        artist: String,
        lines: List<LyricLine>
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "请先在设置中填写 DeepSeek API Key 才能使用 AI 翻译歌词" }
            require(lines.isNotEmpty()) { "当前歌曲暂无同步歌词" }

            val indexedLines = lines.mapIndexedNotNull { idx, line ->
                val text = line.text.trim()
                if (text.isBlank()) null else idx to text
            }.take(180)
            require(indexedLines.isNotEmpty()) { "暂无可翻译的歌词行" }

            val systemPrompt = """
                你是专业歌词翻译，擅长将外语歌词（英/日/韩/法等）翻译为自然、有诗意且贴合歌意的简体中文。
                规则：
                1. 逐行对应输入编号 i 翻译，保持简短优雅，适合与原文双语对照显示。
                2. 如果某一行本身已经是中文、纯拟声词或人名标记，zh 留空字符串 "" 即可。
                3. 严格输出 JSON：
                   { "lines": [ { "i": 0, "zh": "中文翻译" } ] }
            """.trimIndent()

            val userPrompt = buildString {
                appendLine("歌曲：$title - $artist")
                appendLine("请翻译以下歌词：")
                indexedLines.forEach { (i, text) ->
                    append(i)
                    append(": ")
                    appendLine(text)
                }
            }

            val comp = sendChatCompletion(
                task = "歌词翻译",
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = model.trim().ifBlank { "deepseek-chat" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 4096,
                requireJson = true,
                itemCount = indexedLines.size
            )
            val cleaned = extractJsonObject(comp.content)
            val dto = json.decodeFromString(LyricTranslationPayloadDto.serializer(), cleaned)
            val map = dto.lines
                .filter { it.i in lines.indices && !it.zh.isNullOrBlank() }
                .associate { it.i to it.zh.orEmpty().trim() }
            require(map.isNotEmpty()) { "歌词无需翻译或未返回有效译文" }
            map
        }
    }

    /**
     * Categorizes tracks into canonical mood/scene buckets in small reliable chunks (40 per request)
     * so output never exceeds token limits or truncates JSON.
     */
    suspend fun tagLibraryMoods(
        apiKey: String,
        baseUrl: String,
        model: String,
        tracks: List<Track>
    ): Result<Map<String, List<String>>> = withContext(Dispatchers.IO) {
        val cleanModel = model.trim().ifBlank { "deepseek-chat" }
        val endpoint = resolveChatCompletionsUrl(baseUrl)
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "请先在设置中填写 DeepSeek API Key" }
            val totalBatch = tracks.take(120)
            require(totalBatch.isNotEmpty()) { "没有待打标的曲目" }

            // Chunk into 40-track batches to avoid max_tokens truncation and timeout
            val chunks = totalBatch.chunked(40)
            val combinedResult = LinkedHashMap<String, List<String>>()
            var lastError: Throwable? = null

            for ((chunkIndex, chunk) in chunks.withIndex()) {
                val chunkRes = runCatching {
                    tagMoodChunk(
                        apiKey = cleanKey,
                        baseUrl = baseUrl,
                        model = cleanModel,
                        batch = chunk,
                        chunkLabel = "${chunkIndex + 1}/${chunks.size}"
                    )
                }
                chunkRes.onSuccess { partial ->
                    combinedResult.putAll(partial)
                }.onFailure { err ->
                    lastError = err
                    // If first chunk already failed with auth/network error, abort immediately
                    if (combinedResult.isEmpty() && chunkIndex == 0) {
                        throw err
                    }
                }
            }

            if (combinedResult.isEmpty()) {
                throw lastError ?: IOException("AI 未返回有效场景分类标签，请查看诊断日志")
            }
            recordLog(
                AiDiagnosticEntry(
                    task = "场景电台分类(${totalBatch.size}首)",
                    model = cleanModel,
                    endpoint = endpoint,
                    success = true,
                    itemCount = totalBatch.size,
                    summary = "成功分类 ${combinedResult.size}/${totalBatch.size} 首歌曲"
                )
            )
            combinedResult
        }.onFailure { err ->
            recordLog(
                AiDiagnosticEntry(
                    task = "场景电台分类",
                    model = cleanModel,
                    endpoint = endpoint,
                    success = false,
                    itemCount = tracks.size.coerceAtMost(120),
                    summary = err.message ?: err.javaClass.simpleName
                )
            )
        }
    }

    private suspend fun tagMoodChunk(
        apiKey: String,
        baseUrl: String,
        model: String,
        batch: List<Track>,
        chunkLabel: String
    ): Map<String, List<String>> {
        val systemPrompt = """
            你是音乐情绪与场景分类专家。请为下方曲目列表中的每首歌分配 1~2 个最贴切的标签。
            只能从这 7 个标签中选择：${CANONICAL_MOOD_TAGS.joinToString("、")}。
            只输出纯 JSON（不要任何解释或代码块）：
            {"items":[{"idx":1,"tags":["深夜","治愈"]}]}
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("请为以下 ${batch.size} 首歌曲分配场景标签（每首 1~2 个）：")
            batch.forEachIndexed { i, t ->
                append('[')
                append(i + 1)
                append("] ")
                append(t.title.take(32))
                append(" - ")
                append(t.artist.take(22))
                if (!t.genre.isNullOrBlank()) {
                    append(" | ")
                    append(t.genre.take(14))
                }
                if (t.year != null && t.year > 1900) {
                    append(" | ")
                    append(t.year)
                }
                append('\n')
            }
        }

        val comp = sendChatCompletion(
            task = "场景分类批次 $chunkLabel",
            apiKey = apiKey,
            baseUrl = baseUrl,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            maxTokens = 3000,
            requireJson = true,
            itemCount = batch.size
        )

        val parsed = try {
            parseMoodTagsResponse(comp.content, batch)
        } catch (e: Exception) {
            recordLog(
                AiDiagnosticEntry(
                    task = "场景分类解析 $chunkLabel",
                    model = model,
                    endpoint = comp.endpoint,
                    success = false,
                    httpCode = comp.httpCode,
                    finishReason = comp.finishReason,
                    promptChars = systemPrompt.length + userPrompt.length,
                    itemCount = batch.size,
                    summary = "解析失败: ${e.message}",
                    rawSnippet = comp.content
                )
            )
            throw IOException("场景分类返回解析失败：${e.message}", e)
        }

        if (parsed.isEmpty()) {
            recordLog(
                AiDiagnosticEntry(
                    task = "场景分类解析 $chunkLabel",
                    model = model,
                    endpoint = comp.endpoint,
                    success = false,
                    httpCode = comp.httpCode,
                    finishReason = comp.finishReason,
                    promptChars = systemPrompt.length + userPrompt.length,
                    itemCount = batch.size,
                    summary = "解析后无有效标签（可能是编号或标签名不匹配）",
                    rawSnippet = comp.content
                )
            )
            throw IOException("AI 返回内容中未匹配到有效场景标签（可查看诊断日志）")
        }
        return parsed
    }

    fun encodeTranslationsMap(map: Map<Int, String>): String {
        return json.encodeToString(map.mapKeys { it.key.toString() })
    }

    fun decodeTranslationsMap(raw: String): Map<Int, String> {
        return runCatching {
            json.decodeFromString<Map<String, String>>(raw)
                .mapNotNull { (k, v) -> k.toIntOrNull()?.let { it to v } }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    internal fun parsePlaylistResponse(
        rawJson: String,
        candidates: List<Track>,
        scenePrompt: String? = null
    ): AiGeneratedPlaylist {
        val cleaned = extractJsonObjectOrArray(rawJson)
        var title = "AI 专属歌单"
        var description = "基于你的私人曲库与听歌习惯智能策划"
        var moodTag = "AI 定制"
        val rawPicks = mutableListOf<Pair<Int, String>>()

        val rootElement = runCatching { json.parseToJsonElement(cleaned) }.getOrNull()
        when (rootElement) {
            is JsonObject -> {
                rootElement.stringField("title", "name", "playlistTitle")?.let { title = it }
                rootElement.stringField("description", "desc", "summary")?.let { description = it }
                rootElement.stringField("moodTag", "mood", "tag", "mood_tag")?.let { moodTag = it }

                val picksArray = rootElement.arrayField("picks", "tracks", "songs", "items", "list", "playlist")
                picksArray?.forEach { elem ->
                    extractPickFromElement(elem)?.let { rawPicks += it }
                }
            }
            is JsonArray -> {
                rootElement.forEach { elem ->
                    extractPickFromElement(elem)?.let { rawPicks += it }
                }
            }
            else -> {
                // Fallback recovery for truncated JSON responses (e.g. finish_reason=length)
                recoverTruncatedPlaylist(cleaned).let { (recTitle, recDesc, recMood, recPicks) ->
                    recTitle?.let { title = it }
                    recDesc?.let { description = it }
                    recMood?.let { moodTag = it }
                    rawPicks.addAll(recPicks)
                }
            }
        }

        // Secondary recovery if JSON parsed as object/array but picks were empty due to non-standard structure
        if (rawPicks.isEmpty()) {
            recoverTruncatedPlaylist(cleaned).let { (recTitle, recDesc, recMood, recPicks) ->
                if (title == "AI 专属歌单" && recTitle != null) title = recTitle
                if (description.startsWith("基于你的私人") && recDesc != null) description = recDesc
                if (moodTag == "AI 定制" && recMood != null) moodTag = recMood
                rawPicks.addAll(recPicks)
            }
        }

        val seenIds = HashSet<String>()
        val mapped = rawPicks.mapNotNull { (idx, reason) ->
            val zeroBased = idx - 1
            val track = candidates.getOrNull(zeroBased) ?: return@mapNotNull null
            if (!seenIds.add(track.id)) return@mapNotNull null
            AiTrackPick(
                track = track,
                reason = reason.trim().ifBlank { "契合你的常听品味" }
            )
        }
        require(mapped.isNotEmpty()) {
            "AI 返回内容中未找到有效曲目编号（原始片段：${cleaned.take(120).replace('\n', ' ')}）"
        }
        return AiGeneratedPlaylist(
            title = title.trim().ifBlank { "AI 专属歌单" },
            description = description.trim().ifBlank { "基于你的私人曲库与听歌习惯智能策划" },
            moodTag = moodTag.trim().ifBlank { "AI 定制" },
            picks = mapped,
            candidatePoolSize = candidates.size,
            scenePrompt = scenePrompt
        )
    }

    internal fun parseMoodTagsResponse(
        rawJson: String,
        batch: List<Track>
    ): Map<String, List<String>> {
        val cleaned = extractJsonObjectOrArray(rawJson)
        val rawItems = mutableListOf<Pair<Int, List<String>>>()

        val rootElement = runCatching { json.parseToJsonElement(cleaned) }.getOrNull()
        when (rootElement) {
            is JsonObject -> {
                val arr = rootElement.arrayField("items", "tracks", "songs", "results", "list", "data")
                if (arr != null) {
                    arr.forEach { elem -> extractMoodItemFromElement(elem)?.let { rawItems += it } }
                } else {
                    // Support map shape like {"1": ["深夜"], "2": ["治愈"]}
                    rootElement.entries.forEach { (k, v) ->
                        val idx = parseFlexibleInt(k) ?: return@forEach
                        val tags = extractTagsList(v)
                        if (tags.isNotEmpty()) rawItems += idx to tags
                    }
                }
            }
            is JsonArray -> {
                rootElement.forEach { elem -> extractMoodItemFromElement(elem)?.let { rawItems += it } }
            }
            else -> {
                rawItems.addAll(recoverTruncatedMoodItems(cleaned))
            }
        }

        if (rawItems.isEmpty()) {
            rawItems.addAll(recoverTruncatedMoodItems(cleaned))
        }

        val result = LinkedHashMap<String, List<String>>()
        rawItems.forEach { (idx, tags) ->
            val track = batch.getOrNull(idx - 1) ?: return@forEach
            val normalized = tags.mapNotNull { normalizeMoodTag(it) }.distinct().take(2)
            if (normalized.isNotEmpty()) {
                result[track.id] = normalized
            }
        }
        return result
    }

    private fun extractPickFromElement(elem: JsonElement): Pair<Int, String>? {
        return when (elem) {
            is JsonPrimitive -> {
                val idx = parseFlexibleInt(elem.contentOrNull) ?: return null
                idx to ""
            }
            is JsonObject -> {
                val idxVal = elem["idx"] ?: elem["index"] ?: elem["id"] ?: elem["no"] ?: elem["number"]
                val idx = (idxVal as? JsonPrimitive)?.let { it.intOrNull ?: parseFlexibleInt(it.contentOrNull) }
                    ?: return null
                val reason = elem.stringField("reason", "comment", "why", "desc").orEmpty()
                idx to reason
            }
            else -> null
        }
    }

    private fun extractMoodItemFromElement(elem: JsonElement): Pair<Int, List<String>>? {
        if (elem !is JsonObject) return null
        val idxVal = elem["idx"] ?: elem["index"] ?: elem["id"] ?: elem["no"] ?: elem["i"]
        val idx = (idxVal as? JsonPrimitive)?.let { it.intOrNull ?: parseFlexibleInt(it.contentOrNull) }
            ?: return null
        val tagsElem = elem["tags"] ?: elem["moods"] ?: elem["scenes"] ?: elem["tag"] ?: elem["mood"]
        val tags = extractTagsList(tagsElem)
        return if (tags.isNotEmpty()) idx to tags else null
    }

    private fun extractTagsList(elem: JsonElement?): List<String> {
        return when (elem) {
            is JsonArray -> elem.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }
            is JsonPrimitive -> elem.contentOrNull.orEmpty()
                .split(',', '、', '/', '，', ';', ' ')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            else -> emptyList()
        }
    }

    private fun recoverTruncatedPlaylist(text: String): Quadruple<String?, String?, String?, List<Pair<Int, String>>> {
        val title = Regex("\"title\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.getOrNull(1)
        val desc = Regex("\"description\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.getOrNull(1)
        val mood = Regex("\"moodTag\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.getOrNull(1)
        val picks = mutableListOf<Pair<Int, String>>()
        val objRegex = Regex("\\{[^{}]*\"(?:idx|index|id)\"\\s*:\\s*\"?\\[?(\\d+)\\]?\"?[^{}]*\\}")
        val reasonRegex = Regex("\"reason\"\\s*:\\s*\"([^\"]*)\"")
        objRegex.findAll(text).forEach { m ->
            val idx = m.groupValues[1].toIntOrNull() ?: return@forEach
            val reason = reasonRegex.find(m.value)?.groupValues?.getOrNull(1).orEmpty()
            picks += idx to reason
        }
        return Quadruple(title, desc, mood, picks)
    }

    private fun recoverTruncatedMoodItems(text: String): List<Pair<Int, List<String>>> {
        val items = mutableListOf<Pair<Int, List<String>>>()
        val objRegex = Regex("\\{[^{}]*\"(?:idx|index|id|i)\"\\s*:\\s*\"?\\[?(\\d+)\\]?\"?[^{}]*\"(?:tags|moods|scenes)\"\\s*:\\s*\\[([^\\]]*)\\][^{}]*\\}")
        objRegex.findAll(text).forEach { m ->
            val idx = m.groupValues[1].toIntOrNull() ?: return@forEach
            val tagsRaw = m.groupValues[2]
            val tags = Regex("\"([^\"]+)\"").findAll(tagsRaw).map { it.groupValues[1].trim() }.toList()
            if (tags.isNotEmpty()) items += idx to tags
        }
        return items
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun JsonObject.stringField(vararg keys: String): String? {
        for (key in keys) {
            val v = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()
            if (!v.isNullOrBlank() && !v.equals("null", ignoreCase = true)) return v
        }
        return null
    }

    private fun JsonObject.arrayField(vararg keys: String): JsonArray? {
        for (key in keys) {
            val arr = this[key] as? JsonArray
            if (arr != null) return arr
        }
        return null
    }

    private suspend fun sendChatCompletion(
        task: String,
        apiKey: String,
        baseUrl: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        requireJson: Boolean,
        itemCount: Int = 0
    ): CompletionResult {
        val endpoint = resolveChatCompletionsUrl(baseUrl)
        val isReasoner = isReasoningModel(model)
        val effectiveMaxTokens = if (isReasoner) maxOf(maxTokens, 8192) else maxTokens
        val promptChars = systemPrompt.length + userPrompt.length

        suspend fun executeRequest(useJsonFormat: Boolean): CompletionResult {
            val reqObj = ChatCompletionRequest(
                model = model,
                messages = listOf(
                    ChatMessage(role = "system", content = systemPrompt),
                    ChatMessage(role = "user", content = userPrompt)
                ),
                temperature = if (isReasoner) null else 0.7,
                max_tokens = effectiveMaxTokens,
                response_format = if (useJsonFormat && !isReasoner) ResponseFormat("json_object") else null
            )
            val bodyStr = json.encodeToString(ChatCompletionRequest.serializer(), reqObj)
            val request = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .post(bodyStr.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val (httpCode, isSuccessful, respBody) = httpClient.newCall(request).awaitHttpResult()
            if (!isSuccessful) {
                val errMsg = runCatching {
                    json.decodeFromString(ChatCompletionResponse.serializer(), respBody).error?.message
                }.getOrNull()

                // Auto-retry without response_format if custom/proxy endpoint rejects json_object
                if (httpCode == 400 && useJsonFormat && !isReasoner) {
                    recordLog(
                        AiDiagnosticEntry(
                            task = "$task (自动降级重试)",
                            model = model,
                            endpoint = endpoint,
                            success = false,
                            httpCode = httpCode,
                            promptChars = promptChars,
                            itemCount = itemCount,
                            summary = "HTTP 400 (${errMsg ?: "response_format不兼容"})，已自动关闭 json_object 重试",
                            rawSnippet = respBody
                        )
                    )
                    return executeRequest(useJsonFormat = false)
                }

                val hint = when (httpCode) {
                    401 -> "API Key 无效或已过期 (HTTP 401)"
                    402 -> "DeepSeek 账户余额不足 (HTTP 402)"
                    429 -> "请求过于频繁或额度受限 (HTTP 429)"
                    else -> errMsg ?: "DeepSeek 接口异常 (HTTP $httpCode)"
                }
                recordLog(
                    AiDiagnosticEntry(
                        task = task,
                        model = model,
                        endpoint = endpoint,
                        success = false,
                        httpCode = httpCode,
                        promptChars = promptChars,
                        itemCount = itemCount,
                        summary = hint,
                        rawSnippet = respBody
                    )
                )
                throw IOException(hint)
            }

            val parsed = runCatching {
                json.decodeFromString(ChatCompletionResponse.serializer(), respBody)
            }.getOrElse { parseErr ->
                recordLog(
                    AiDiagnosticEntry(
                        task = task,
                        model = model,
                        endpoint = endpoint,
                        success = false,
                        httpCode = httpCode,
                        promptChars = promptChars,
                        itemCount = itemCount,
                        summary = "接口返回非标准 JSON 响应包: ${parseErr.message}",
                        rawSnippet = respBody
                    )
                )
                throw IOException("AI 接口返回格式异常（非标准 OpenAI 响应体，可查看诊断日志）", parseErr)
            }

            parsed.error?.message?.let { apiErr ->
                recordLog(
                    AiDiagnosticEntry(
                        task = task,
                        model = model,
                        endpoint = endpoint,
                        success = false,
                        httpCode = httpCode,
                        promptChars = promptChars,
                        itemCount = itemCount,
                        summary = "接口业务错误: $apiErr",
                        rawSnippet = respBody
                    )
                )
                throw IOException(apiErr)
            }

            val choice = parsed.choices.firstOrNull()
            val rawContent = choice?.message?.content?.trim().orEmpty()
            val reasoning = choice?.message?.reasoning_content?.trim()
            val finishReason = choice?.finish_reason

            val finalContent = if (rawContent.isNotBlank()) {
                rawContent
            } else {
                val reasonHint = if (finishReason == "length") {
                    "模型思考/输出超出长度上限被截断（finish_reason=length），建议切换为 deepseek-chat 模型"
                } else {
                    "DeepSeek 返回了空内容（finish_reason=${finishReason ?: "unknown"}），请重试"
                }
                recordLog(
                    AiDiagnosticEntry(
                        task = task,
                        model = model,
                        endpoint = endpoint,
                        success = false,
                        httpCode = httpCode,
                        finishReason = finishReason,
                        promptChars = promptChars,
                        itemCount = itemCount,
                        summary = reasonHint,
                        rawSnippet = respBody
                    )
                )
                throw IOException(reasonHint)
            }

            return CompletionResult(
                content = finalContent,
                reasoningContent = reasoning,
                finishReason = finishReason,
                httpCode = httpCode,
                endpoint = endpoint
            )
        }

        return executeRequest(useJsonFormat = requireJson)
    }

    private suspend fun Call.awaitHttpResult(): Triple<Int, Boolean, String> =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val body = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                        if (cont.isActive) {
                            cont.resume(Triple(resp.code, resp.isSuccessful, body))
                        }
                    }
                }
            })
        }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val CANONICAL_MOOD_TAGS = listOf("深夜", "通勤", "治愈", "专注", "复古", "器乐", "高燃")

        private val _diagnosticLogs = MutableStateFlow<List<AiDiagnosticEntry>>(emptyList())
        val diagnosticLogs: StateFlow<List<AiDiagnosticEntry>> = _diagnosticLogs.asStateFlow()

        fun recordLog(entry: AiDiagnosticEntry) {
            _diagnosticLogs.update { list -> (listOf(entry) + list).take(30) }
        }

        fun clearDiagnosticLogs() {
            _diagnosticLogs.value = emptyList()
        }

        fun formatAllDiagnosticLogs(): String {
            val entries = _diagnosticLogs.value
            if (entries.isEmpty()) return "暂无 AI 调用诊断日志"
            return entries.joinToString("\n\n────────\n\n") { it.formatText() }
        }

        private fun isReasoningModel(model: String): Boolean {
            val lower = model.lowercase()
            return lower.contains("reasoner") ||
                lower.contains("deepseek-r1") ||
                lower.contains("thinking") ||
                lower.startsWith("o1") ||
                lower.startsWith("o3")
        }

        fun normalizeMoodTag(raw: String): String? {
            val t = raw.trim().removePrefix("#")
            if (t in CANONICAL_MOOD_TAGS) return t
            return when {
                t.contains("深夜") || t.contains("夜晚") || t.contains("助眠") || t.contains("微醺") || t.contains("伤感") || t.contains("emo") -> "深夜"
                t.contains("通勤") || t.contains("开车") || t.contains("驾驶") || t.contains("旅行") || t.contains("路上") -> "通勤"
                t.contains("治愈") || t.contains("温柔") || t.contains("轻松") || t.contains("舒缓") || t.contains("民谣") || t.contains("温暖") -> "治愈"
                t.contains("专注") || t.contains("学习") || t.contains("工作") || t.contains("安静") || t.contains("阅读") -> "专注"
                t.contains("复古") || t.contains("怀旧") || t.contains("老歌") || t.contains("经典") || t.contains("爵士") -> "复古"
                t.contains("器乐") || t.contains("纯音乐") || t.contains("钢琴") || t.contains("古典") || t.contains("轻音乐") || t.contains("原声") || t.contains("OST") -> "器乐"
                t.contains("高燃") || t.contains("运动") || t.contains("摇滚") || t.contains("电子") || t.contains("节奏") || t.contains("提神") || t.contains("热血") || t.contains("律动") -> "高燃"
                else -> null
            }
        }

        private fun parseFlexibleInt(raw: String?): Int? {
            if (raw.isNullOrBlank()) return null
            val digits = raw.trim()
                .removePrefix("[")
                .removeSuffix("]")
                .removePrefix("#")
                .trim()
            return digits.toIntOrNull() ?: Regex("\\d+").find(digits)?.value?.toIntOrNull()
        }

        fun resolveChatCompletionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/').ifBlank { "https://api.deepseek.com" }
            return when {
                trimmed.endsWith("/chat/completions", ignoreCase = true) -> trimmed
                trimmed.endsWith("/v1", ignoreCase = true) -> "$trimmed/chat/completions"
                else -> "$trimmed/chat/completions"
            }
        }

        fun stripThinkBlocks(raw: String): String {
            return raw.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "").trim()
        }

        fun extractJsonObject(raw: String): String {
            val noThink = stripThinkBlocks(raw)
            val fencedMatch = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(noThink)
            val candidate = (fencedMatch?.groupValues?.getOrNull(1) ?: noThink).trim()
            val start = candidate.indexOf('{')
            val end = candidate.lastIndexOf('}')
            return if (start >= 0 && end > start) candidate.substring(start, end + 1) else candidate
        }

        fun extractJsonObjectOrArray(raw: String): String {
            val noThink = stripThinkBlocks(raw)
            val fencedMatch = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(noThink)
            val candidate = (fencedMatch?.groupValues?.getOrNull(1) ?: noThink).trim()
            val objStart = candidate.indexOf('{')
            val arrStart = candidate.indexOf('[')
            return when {
                objStart >= 0 && (arrStart < 0 || objStart < arrStart) -> {
                    val objEnd = candidate.lastIndexOf('}')
                    if (objEnd > objStart) candidate.substring(objStart, objEnd + 1) else candidate.substring(objStart)
                }
                arrStart >= 0 -> {
                    val arrEnd = candidate.lastIndexOf(']')
                    if (arrEnd > arrStart) candidate.substring(arrStart, arrEnd + 1) else candidate.substring(arrStart)
                }
                else -> candidate
            }
        }

        /**
         * Stratified candidate pool sampling up to [maxCandidates] (default 450, configurable 300~500).
         * If the library size is <= maxCandidates, sends the entire library for 100% recall.
         */
        fun buildCandidatePool(
            tracks: List<Track>,
            starredTracks: List<Track>,
            history: List<PlayHistoryEntity>,
            maxCandidates: Int = 450
        ): List<Track> {
            val allById = LinkedHashMap<String, Track>()
            starredTracks.forEach { allById[it.id] = it.copy(isStarred = true) }
            tracks.forEach { t ->
                val existing = allById[t.id]
                allById[t.id] = if (existing != null) t.copy(isStarred = true) else t
            }
            val allTracks = allById.values.toList()
            if (allTracks.size <= maxCandidates) return allTracks

            val localCounts = history.groupingBy { it.trackId }.eachCount()
            fun plays(t: Track): Int = maxOf(t.playCount, localCounts[t.id] ?: 0)

            val selected = LinkedHashMap<String, Track>(maxCandidates)
            fun addUpTo(source: Iterable<Track>, quota: Int) {
                var added = 0
                for (t in source) {
                    if (selected.size >= maxCandidates || added >= quota) break
                    if (selected.putIfAbsent(t.id, t) == null) {
                        added++
                    }
                }
            }

            // 1. Top frequently played tracks (~25%)
            val frequent = allTracks.sortedByDescending { plays(it) }
            addUpTo(frequent.filter { plays(it) > 0 }, (maxCandidates * 0.25).toInt())

            // 2. Starred / favorite tracks (~20%)
            val favorites = allTracks.filter { it.isStarred }.shuffled()
            addUpTo(favorites, (maxCandidates * 0.20).toInt())

            // 3. Recently played & newly added tracks (~15%)
            val recentIds = history.take(120).map { it.trackId }.toSet()
            val recentTracks = allTracks.filter { it.id in recentIds }
            val newestTracks = allTracks.sortedByDescending { it.createdMs ?: 0L }.take(120)
            addUpTo((recentTracks + newestTracks).shuffled(), (maxCandidates * 0.15).toInt())

            // 4. Deep cuts from user's top artists & top genres (~20%)
            val topArtists = allTracks
                .groupBy { it.artist.trim().lowercase() }
                .entries
                .sortedByDescending { (_, list) ->
                    list.sumOf { plays(it) + if (it.isStarred) 3 else 0 }
                }
                .take(20)
                .map { it.key }
                .toSet()

            val topGenres = allTracks
                .mapNotNull { t -> t.genre?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { it to (plays(t) + if (t.isStarred) 2 else 0) } }
                .groupBy({ it.first }, { it.second })
                .entries
                .sortedByDescending { it.value.sum() }
                .take(6)
                .map { it.key }
                .toSet()

            val deepCuts = allTracks.filter { t ->
                t.artist.trim().lowercase() in topArtists ||
                    (t.genre?.trim()?.lowercase() in topGenres)
            }.shuffled()
            addUpTo(deepCuts, (maxCandidates * 0.20).toInt())

            // 5. Fill remaining slots (~20%+) with random exploration from rest of library
            val remaining = allTracks.filterNot { it.id in selected }.shuffled()
            addUpTo(remaining, maxCandidates - selected.size)

            return selected.values.toList()
        }

        fun buildListeningProfileSummary(
            tracks: List<Track>,
            history: List<PlayHistoryEntity>
        ): String {
            val localCounts = history.groupingBy { it.trackId }.eachCount()
            fun plays(t: Track): Int = maxOf(t.playCount, localCounts[t.id] ?: 0)

            val topTracks = tracks
                .filter { plays(it) > 0 }
                .sortedByDescending { plays(it) }
                .take(15)

            val topArtists = tracks
                .filter { it.artist.isNotBlank() }
                .groupBy { it.artist.trim() }
                .entries
                .map { (artist, list) ->
                    artist to list.sumOf { plays(it) + if (it.isStarred) 2 else 0 }
                }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(12)

            val topGenres = tracks
                .mapNotNull { t ->
                    t.genre?.trim()?.takeIf { it.isNotBlank() }?.let { it to (plays(t) + if (t.isStarred) 2 else 1) }
                }
                .groupBy({ it.first }, { it.second })
                .entries
                .sortedByDescending { it.value.sum() }
                .take(8)
                .map { it.key }

            val recentPlayed = history.take(12).map { "${it.title} - ${it.artist}" }.distinct()

            return buildString {
                if (topArtists.isNotEmpty()) {
                    appendLine("常听歌手：${topArtists.joinToString("、") { it.first }}")
                }
                if (topGenres.isNotEmpty()) {
                    appendLine("偏好风格：${topGenres.joinToString("、")}")
                }
                if (topTracks.isNotEmpty()) {
                    appendLine("高频常听曲目：${topTracks.joinToString("；") { "${it.title}-${it.artist}(${plays(it)}次)" }}")
                }
                if (recentPlayed.isNotEmpty()) {
                    appendLine("近期播放：${recentPlayed.take(8).joinToString("；")}")
                }
                val starredCount = tracks.count { it.isStarred }
                if (starredCount > 0) {
                    appendLine("候选池中包含收藏曲目：$starredCount 首")
                }
                if (isBlank()) {
                    appendLine("当前暂无历史播放记录，请根据曲库风格多样性精选一张耐听的入门歌单。")
                }
            }.trim()
        }

        private fun formatCandidateCatalog(
            candidates: List<Track>,
            history: List<PlayHistoryEntity>
        ): String {
            val localCounts = history.groupingBy { it.trackId }.eachCount()
            return buildString(candidates.size * 64) {
                candidates.forEachIndexed { idx, track ->
                    val plays = maxOf(track.playCount, localCounts[track.id] ?: 0)
                    append('[')
                    append(idx + 1)
                    append("] ")
                    append(track.title.take(36))
                    append(" - ")
                    append(track.artist.take(24))
                    if (!track.genre.isNullOrBlank()) {
                        append(" | ")
                        append(track.genre.take(14))
                    }
                    if (track.year != null && track.year > 1900) {
                        append(" | ")
                        append(track.year)
                    }
                    if (plays > 0) {
                        append(" | ")
                        append(plays)
                        append("次")
                    }
                    if (track.isStarred) {
                        append(" | ★")
                    }
                    append('\n')
                }
            }
        }
    }
}
