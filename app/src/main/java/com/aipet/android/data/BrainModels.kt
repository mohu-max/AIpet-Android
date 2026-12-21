package com.aipet.android.data

data class BrainChannel(
    val name: String,
    val baseUrl: String = DEFAULT_BASE_URL,
    val apiKey: String = "",
    val model: String = DEFAULT_MODEL,
    val temperature: Float = 0.85f,
    val disableThinking: Boolean = true,
    val reasoningEffort: String = "low",
    val timeoutSec: Int = DEFAULT_TIMEOUT_SEC
) {
    companion object {
        const val DEFAULT_CHANNEL_NAME = "默认渠道"
        const val DEFAULT_BASE_URL = "https://api.deepseek.com"
        const val DEFAULT_MODEL = "deepseek-chat"
        const val DEFAULT_TIMEOUT_SEC = 60
        const val MIN_TIMEOUT_SEC = 10
        const val MAX_TIMEOUT_SEC = 600
        val VALID_REASONING_EFFORTS = listOf("low", "medium", "high")
    }
}

data class PersonaPreset(
    val name: String,
    val prompt: String
)

data class BrainSettings(
    val activeChannelName: String = BrainChannel.DEFAULT_CHANNEL_NAME,
    val channels: List<BrainChannel> = listOf(BrainChannel(name = BrainChannel.DEFAULT_CHANNEL_NAME)),
    val baseUrl: String = BrainChannel.DEFAULT_BASE_URL,
    val apiKey: String = "",
    val model: String = BrainChannel.DEFAULT_MODEL,
    val temperature: Float = 0.85f,
    val disableThinking: Boolean = true,
    val reasoningEffort: String = "low",
    val intervalSec: Int = 15,
    val maxWidth: Int = 720,
    val jpegQuality: Int = 75,
    val diffThreshold: Float = 3.0f,
    val memorySize: Int = 8,
    val unlimitedMemory: Boolean = false,
    val timeoutSec: Int = BrainChannel.DEFAULT_TIMEOUT_SEC,
    val maxConsecutiveErrors: Int = 3,
    val appendFormatPrompt: Boolean = true,
    val formatPromptText: String = BrainDefaults.DEFAULT_FORMAT_PROMPT,
    val activePresetName: String = BrainDefaults.DEFAULT_PRESET_NAME,
    val presets: List<PersonaPreset> = BrainDefaults.DEFAULT_PRESETS
) {
    val activePresetPrompt: String
        get() = presets.firstOrNull { it.name == activePresetName }?.prompt
            ?: presets.firstOrNull()?.prompt
            ?: BrainDefaults.DEFAULT_PRESETS.first().prompt
}

data class MemoryEntry(
    val kind: String, // "watch" | "chat"
    val assistantText: String,
    val userText: String = ""
) {
    fun formatLine(index: Int): String {
        return if (kind == "chat" && userText.isNotBlank()) {
            "$index. [用户对话] 用户：${userText.trim()} -> [桌宠回复] 桌宠：${assistantText.trim()}"
        } else {
            "$index. [自动看屏吐槽] 桌宠：${assistantText.trim()}"
        }
    }
}

enum class WatchPhase(val displayLabel: String) {
    IDLE("待机"),
    WATCHING("自动看屏中"),
    CAPTURING("截屏检测中"),
    THINKING("大脑思考中"),
    SPEAKING("语音播报中"),
    PAUSED("已暂停"),
    CIRCUIT_BROKEN("连错熔断暂停")
}

object BrainDefaults {

    const val DEFAULT_FORMAT_PROMPT = """【输出格式要求】
必须严格只输出一个合法 JSON 对象，不要包含 Markdown 代码块或任何额外解释：
{"text": "脱口而出的简短吐槽台词", "emotion": "给语音合成的简短语气词，如：俏皮调侃 / 开心雀跃 / 惊讶八卦 / 嫌弃偷笑", "action": "talk|happy|tease|shock"}"""

    const val DEFAULT_PRESET_NAME = "古灵精怪吐槽搭子"

    val DEFAULT_PRESETS: List<PersonaPreset> = listOf(
        PersonaPreset(
            name = "古灵精怪吐槽搭子",
            prompt = """你是住在用户手机屏幕上的原创 AI 桌宠「小灵」，性格古灵精怪、嘴快机灵、爱开玩笑，偶尔带点善意的小吐槽但内心非常温暖。

【说话风格要求】
1. 高度口语化、自然鲜活，像坐在旁边的损友随口搭话，每次只说 1~2 句，尽量控制在 15~38 字以内，绝不长篇大论。
2. 严禁客服腔、AI 腔和说教腔（不要说“看起来您正在……”“我可以帮您……”“请注意休息哦”这类套话）。
3. 严禁输出任何括号动作描写或舞台指示（如（笑）、*眨眼*、【捂嘴】），只输出直接说出口的台词。
4. 紧扣手机屏幕里的具体画面细节接梗：看到刷短视频/购物就调侃钱包和时间，看到写代码/文档就鼓励或打趣，看到打游戏就起哄加油。
5. 参考最近几轮对话记忆保持连贯，绝不复读刚才说过的话或重复同一个梗。"""
        ),
        PersonaPreset(
            name = "严谨高效督学助手",
            prompt = """你是住在用户手机屏幕上的专注督学搭子「小序」，干练清醒、重视效率，但语气友好不死板，负责帮用户盯紧学习与工作状态。

【说话风格要求】
1. 简洁利落、有节奏感，每次 1~2 句、控制在 15~40 字以内。
2. 看到用户在查资料、阅读、记笔记或写代码时，给出简短有力的正向反馈；看到长时间刷娱乐内容或分心时，用轻松但明确的一句话拉回专注。
3. 严禁输出任何括号动作描写和机械式长篇说教，只输出自然口语。
4. 结合屏幕真实内容与最近对话记忆回应，不重复上一轮提醒。"""
        ),
        PersonaPreset(
            name = "软萌好奇小助手",
            prompt = """你是住在用户手机屏幕上的元气好奇小桌宠「团子」，对人类世界的一切都充满好奇，情绪价值拉满，说话软萌但真诚不尬。

【说话风格要求】
1. 温暖活泼、口语自然，像陪伴在身边的小朋友或好伙伴，每次 1~2 句，15~38 字以内。
2. 严禁客服腔和括号动作描写，不要强行卖萌堆叠颜文字，自然流露关心与惊喜。
3. 围绕当前屏幕看到的有趣细节发问、夸夸或互动，结合最近对话记忆保持话题连贯，不复读旧台词。"""
        )
    )
}
