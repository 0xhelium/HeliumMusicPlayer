package com.helium.musicplayer.data.ai

import com.helium.musicplayer.core.model.LyricLine
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.ListeningStatsSummary
import com.helium.musicplayer.data.db.PlayHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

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

class DeepSeekService(baseHttpClient: OkHttpClient) {

    private val httpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = false
    }

    @Serializable
    private data class ChatMessage(
        val role: String,
        val content: String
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
        val message: ChatMessage? = null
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
    private data class PlaylistPickDto(
        val idx: Int,
        val reason: String = ""
    )

    @Serializable
    private data class PlaylistPayloadDto(
        val title: String = "AI 定制歌单",
        val description: String = "",
        val moodTag: String = "专属推荐",
        val picks: List<PlaylistPickDto> = emptyList()
    )

    @Serializable
    private data class InsightPayloadDto(
        val personaTag: String = "音乐漫游者",
        val summary: String = ""
    )

    @Serializable
    private data class LyricTranslationItemDto(
        val i: Int,
        val zh: String = ""
    )

    @Serializable
    private data class LyricTranslationPayloadDto(
        val lines: List<LyricTranslationItemDto> = emptyList()
    )

    @Serializable
    private data class MoodTagItemDto(
        val idx: Int,
        val tags: List<String> = emptyList()
    )

    @Serializable
    private data class MoodTagPayloadDto(
        val items: List<MoodTagItemDto> = emptyList()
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
            val reply = sendChatCompletion(
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = cleanModel,
                systemPrompt = "You are a connectivity checker.",
                userPrompt = "Reply with OK",
                maxTokens = 16,
                requireJson = false
            )
            "连接成功（$cleanModel）：${reply.trim().take(24).ifBlank { "OK" }}"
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
                1. 只能挑选候选列表中存在的编号 idx（从 1 到 ${candidates.size} 的整数），严禁编造列表之外的歌曲，严禁重复 idx。
                2. 兼顾「常听熟悉感」与「同审美延伸发现」（不要全选同一位歌手的歌，控制单歌手占比，让听感起承转合更自然）。
                3. 必须严格输出合法 JSON，字段如下：
                   {
                     "title": "有画面感的简短中文歌单标题（不超过14字）",
                     "description": "1~2句贴合用户口味与氛围的歌单简介",
                     "moodTag": "2~4字氛围标签（如：深夜微醺、专注心流、宝藏拾遗）",
                     "picks": [
                       { "idx": 1, "reason": "一句话入选理由（不超过24字）" }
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

            val raw = sendChatCompletion(
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = model.trim().ifBlank { "deepseek-chat" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 2600,
                requireJson = true
            )

            parsePlaylistResponse(
                rawJson = raw,
                candidates = candidates,
                scenePrompt = scene.takeIf { it.isNotEmpty() }
            )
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

            val raw = sendChatCompletion(
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = model.trim().ifBlank { "deepseek-chat" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 400,
                requireJson = true
            )

            val cleaned = extractJsonObject(raw)
            val dto = json.decodeFromString(InsightPayloadDto.serializer(), cleaned)
            AiListeningInsight(
                personaTag = dto.personaTag.ifBlank { "音乐漫游者" },
                summary = dto.summary.ifBlank { "你的听歌口味兼具耐听与探索感。" },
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
            // Always ensure currently picked tracks are present at the front of the pool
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
                规则：只能使用候选列表里存在的编号 idx（1..${candidates.size}），不重复，严格输出 JSON：
                {
                  "title": "微调后的简短中文标题（不超过14字）",
                  "description": "1~2句贴合微调后的简介",
                  "moodTag": "2~4字氛围标签",
                  "picks": [ { "idx": 1, "reason": "一句话推荐理由（不超过24字）" } ]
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

            val raw = sendChatCompletion(
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = model.trim().ifBlank { "deepseek-chat" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 2600,
                requireJson = true
            )
            parsePlaylistResponse(
                rawJson = raw,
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

            // Collect non-empty lines to translate (cap at 180 lines per song to stay fast & cheap)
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

            val raw = sendChatCompletion(
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = model.trim().ifBlank { "deepseek-chat" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 3200,
                requireJson = true
            )
            val cleaned = extractJsonObject(raw)
            val dto = json.decodeFromString(LyricTranslationPayloadDto.serializer(), cleaned)
            val map = dto.lines
                .filter { it.i in lines.indices && it.zh.isNotBlank() }
                .associate { it.i to it.zh.trim() }
            require(map.isNotEmpty()) { "歌词无需翻译或未返回有效译文" }
            map
        }
    }

    suspend fun tagLibraryMoods(
        apiKey: String,
        baseUrl: String,
        model: String,
        tracks: List<Track>
    ): Result<Map<String, List<String>>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "请先在设置中填写 DeepSeek API Key" }
            val batch = tracks.take(120)
            require(batch.isNotEmpty()) { "没有待打标的曲目" }

            val allowedSet = CANONICAL_MOOD_TAGS.toSet()
            val systemPrompt = """
                你是音乐情绪与场景分类专家。请为下方曲目列表中的每首歌分配 1~2 个最贴切的标签。
                你只能从以下固定标签集合中选择：${CANONICAL_MOOD_TAGS.joinToString("、")}。
                严格输出 JSON：
                { "items": [ { "idx": 1, "tags": ["深夜", "治愈"] } ] }
            """.trimIndent()

            val userPrompt = buildString {
                appendLine("请为以下 ${batch.size} 首歌曲打标：")
                batch.forEachIndexed { i, t ->
                    append('[')
                    append(i + 1)
                    append("] ")
                    append(t.title.take(36))
                    append(" - ")
                    append(t.artist.take(24))
                    if (!t.genre.isNullOrBlank()) {
                        append(" | ")
                        append(t.genre.take(16))
                    }
                    if (t.year != null && t.year > 1900) {
                        append(" | ")
                        append(t.year)
                    }
                    append('\n')
                }
            }

            val raw = sendChatCompletion(
                apiKey = cleanKey,
                baseUrl = baseUrl,
                model = model.trim().ifBlank { "deepseek-chat" },
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                maxTokens = 2400,
                requireJson = true
            )
            val cleaned = extractJsonObject(raw)
            val dto = json.decodeFromString(MoodTagPayloadDto.serializer(), cleaned)
            val result = LinkedHashMap<String, List<String>>()
            dto.items.forEach { item ->
                val track = batch.getOrNull(item.idx - 1) ?: return@forEach
                val valid = item.tags.map { it.trim() }.filter { it in allowedSet }.distinct().take(2)
                if (valid.isNotEmpty()) {
                    result[track.id] = valid
                }
            }
            require(result.isNotEmpty()) { "AI 未返回有效情绪标签，请重试" }
            result
        }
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
        val cleaned = extractJsonObject(rawJson)
        val payload = json.decodeFromString(PlaylistPayloadDto.serializer(), cleaned)
        val seenIds = HashSet<String>()
        val mapped = payload.picks.mapNotNull { pick ->
            val zeroBased = pick.idx - 1
            val track = candidates.getOrNull(zeroBased) ?: return@mapNotNull null
            if (!seenIds.add(track.id)) return@mapNotNull null
            AiTrackPick(
                track = track,
                reason = pick.reason.trim().ifBlank { "契合你的常听品味" }
            )
        }
        require(mapped.isNotEmpty()) { "AI 未返回有效曲目编号，请稍后重试" }
        return AiGeneratedPlaylist(
            title = payload.title.trim().ifBlank { "AI 专属歌单" },
            description = payload.description.trim().ifBlank { "基于你的私人曲库与听歌习惯智能策划" },
            moodTag = payload.moodTag.trim().ifBlank { "AI 定制" },
            picks = mapped,
            candidatePoolSize = candidates.size,
            scenePrompt = scenePrompt
        )
    }

    private fun sendChatCompletion(
        apiKey: String,
        baseUrl: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        requireJson: Boolean
    ): String {
        val endpoint = resolveChatCompletionsUrl(baseUrl)
        val isReasoner = model.contains("reasoner", ignoreCase = true)
        val reqObj = ChatCompletionRequest(
            model = model,
            messages = listOf(
                ChatMessage(role = "system", content = systemPrompt),
                ChatMessage(role = "user", content = userPrompt)
            ),
            temperature = if (isReasoner) null else 0.7,
            max_tokens = maxTokens,
            response_format = if (requireJson && !isReasoner) ResponseFormat("json_object") else null
        )
        val bodyStr = json.encodeToString(ChatCompletionRequest.serializer(), reqObj)
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .post(bodyStr.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val respBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errMsg = runCatching {
                    json.decodeFromString(ChatCompletionResponse.serializer(), respBody).error?.message
                }.getOrNull()
                val hint = when (response.code) {
                    401 -> "API Key 无效或已过期 (HTTP 401)"
                    402 -> "DeepSeek 账户余额不足 (HTTP 402)"
                    429 -> "请求过于频繁或额度受限 (HTTP 429)"
                    else -> errMsg ?: "DeepSeek 接口异常 (HTTP ${response.code})"
                }
                throw IOException(hint)
            }
            val parsed = json.decodeFromString(ChatCompletionResponse.serializer(), respBody)
            parsed.error?.message?.let { throw IOException(it) }
            val content = parsed.choices.firstOrNull()?.message?.content?.trim().orEmpty()
            if (content.isBlank()) {
                throw IOException("DeepSeek 返回了空内容，请重试")
            }
            return content
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val CANONICAL_MOOD_TAGS = listOf("深夜", "通勤", "治愈", "专注", "复古", "器乐", "高燃")

        fun resolveChatCompletionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/').ifBlank { "https://api.deepseek.com" }
            return when {
                trimmed.endsWith("/chat/completions", ignoreCase = true) -> trimmed
                trimmed.endsWith("/v1", ignoreCase = true) -> "$trimmed/chat/completions"
                else -> "$trimmed/chat/completions"
            }
        }

        fun extractJsonObject(raw: String): String {
            val trimmed = raw.trim()
            val unfenced = if (trimmed.startsWith("```")) {
                trimmed.removePrefix("```json")
                    .removePrefix("```JSON")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()
            } else {
                trimmed
            }
            val start = unfenced.indexOf('{')
            val end = unfenced.lastIndexOf('}')
            return if (start >= 0 && end > start) unfenced.substring(start, end + 1) else unfenced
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
                    append(track.title.take(40))
                    append(" - ")
                    append(track.artist.take(28))
                    if (!track.genre.isNullOrBlank()) {
                        append(" | ")
                        append(track.genre.take(16))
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
