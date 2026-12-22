package cn.hygxy.campus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * 教务总课表 AI 识别导入工具（兼容 DeepSeek / OpenAI GPT / 通义千问 / 中转站）。
 * 推理等级默认设为最低（低推理开销、低延迟、省额度），不硬编码任何密钥。
 */
object AiScheduleImporter {
    private const val PREF_AI = "hygxy_ai_config"

    data class AiPreset(
        val label: String,
        val baseUrl: String,
        val model: String
    )

    val PRESETS = listOf(
        AiPreset("通义千问 VL (识图推荐)", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-vl-max"),
        AiPreset("OpenAI GPT (识图+文本)", "https://api.openai.com/v1", "gpt-4o-mini"),
        AiPreset("DeepSeek (文本整理)", "https://api.deepseek.com/v1", "deepseek-chat"),
        AiPreset("硅基流动 VL (免费额度多)", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-VL-72B-Instruct")
    )

    data class AiConfig(
        val baseUrl: String,
        val model: String,
        val apiKey: String
    )

    fun getConfig(context: Context): AiConfig {
        val sp = context.getSharedPreferences(PREF_AI, Context.MODE_PRIVATE)
        return AiConfig(
            baseUrl = sp.getString("base_url", PRESETS[0].baseUrl).orEmpty(),
            model = sp.getString("model", PRESETS[0].model).orEmpty(),
            apiKey = sp.getString("api_key", "").orEmpty()
        )
    }

    fun saveConfig(context: Context, baseUrl: String, model: String, apiKey: String) {
        context.getSharedPreferences(PREF_AI, Context.MODE_PRIVATE).edit()
            .putString("base_url", baseUrl.trim().trimEnd('/'))
            .putString("model", model.trim())
            .putString("api_key", apiKey.trim())
            .apply()
    }

    fun recognizeFromImageUri(context: Context, imageUri: Uri, config: AiConfig): List<ScheduleManager.CourseItem> {
        require(config.apiKey.isNotBlank()) { "请先填写 API Key" }
        val base64Img = encodeBitmapToBase64(context, imageUri)

        val prompt = buildSchemaPrompt("请识别这张《学期理论课表》总课表截图中的全部课程：")
        val contentArr = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "text")
                put("text", prompt)
            })
            put(JSONObject().apply {
                put("type", "image_url")
                put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$base64Img"))
            })
        }
        return callChatCompletions(config, contentArr)
    }

    fun recognizeFromText(rawText: String, config: AiConfig): List<ScheduleManager.CourseItem> {
        require(config.apiKey.isNotBlank()) { "请先填写 API Key" }
        require(rawText.isNotBlank()) { "课表文本不能为空" }
        val prompt = buildSchemaPrompt("请把下面这段高校教务课表文本整理为标准课程 JSON 数组：\n\n$rawText")
        return callChatCompletions(config, prompt)
    }

    private fun buildSchemaPrompt(prefix: String): String = """
        $prefix
        严格只返回纯 JSON 数组（不要 markdown 代码块或其它解释文字）。
        每大节对应关系：1=第一大节(08:00-09:40), 2=第二大节(10:00-11:40), 3=第三大节(14:00-15:40), 4=第四大节(16:00-18:35), 5=第五大节(19:00-21:35)。
        星期：1=周一 .. 7=周日。
        注意同一格子里如果用虚线分隔了多门课，必须拆分成多条独立 JSON 记录！去掉课程名末尾单独的 P 或 O 调课标记。
        每条记录字段固定为：
        {"name":"课程名称","teacher":"教师姓名","room":"教室地点","day":1,"slot":1,"weekExpr":"4-15(周)"}
        weekExpr 务必忠实保留周次与单双周（例如 "4-15(周)"、"4-15(双周)"、"4-12,15(周)"、"13(周)"）。
    """.trimIndent()

    private fun callChatCompletions(config: AiConfig, userContent: Any): List<ScheduleManager.CourseItem> {
        val model = config.model.ifBlank { "gpt-4o-mini" }
        val lower = model.lowercase()
        val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"

        val reqJson = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", userContent)
            }))
            // 推理等级默认设为最低，加快响应速度并降低消耗
            when {
                lower.startsWith("o1") || lower.startsWith("o3") || lower.startsWith("o4") -> {
                    put("reasoning_effort", "low")
                }
                lower.contains("gpt-5") -> {
                    put("reasoning_effort", "minimal")
                }
                lower.contains("qwen") || lower.contains("deepseek") || config.baseUrl.contains("dashscope") || config.baseUrl.contains("siliconflow") -> {
                    put("temperature", 0.1)
                    put("enable_thinking", false)
                }
                else -> {
                    put("temperature", 0.1)
                }
            }
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 90000
            doOutput = true
            setRequestProperty("Content-Type", "application/json;charset=UTF-8")
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
        }
        conn.outputStream.use { it.write(reqJson.toString().toByteArray(Charsets.UTF_8)) }

        val stream = if (conn.responseCode in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val respText = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        if (conn.responseCode !in 200..299) {
            if (respText.contains("image_url", true) || respText.contains("vision", true) || respText.contains("multimodal", true)) {
                throw RuntimeException("当前模型（$model）不支持图片输入，请改用 GPT-4o-mini / Qwen-VL-Max 或用文本导入")
            }
            throw RuntimeException("AI 接口返回 ${conn.responseCode}: ${respText.take(220)}")
        }

        val root = JSONObject(respText)
        val rawContent = root.getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
        return parseJsonCourses(rawContent)
    }

    fun parseJsonCourses(rawText: String): List<ScheduleManager.CourseItem> {
        val start = rawText.indexOf('[')
        val end = rawText.lastIndexOf(']')
        if (start < 0 || end <= start) throw RuntimeException("未解析到课表 JSON 数组")
        val arr = JSONArray(rawText.substring(start, end + 1))
        val palette = listOf("#3B82F6", "#10B981", "#F59E0B", "#8B5CF6", "#EC4899", "#06B6D4")
        val list = mutableListOf<ScheduleManager.CourseItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = ScheduleManager.cleanCourseField(o.optString("name"))
            if (name.isEmpty() || ScheduleManager.isCorruptedCourseName(name)) continue
            val teacher = ScheduleManager.cleanCourseField(o.optString("teacher"))
            val room = ScheduleManager.cleanCourseField(o.optString("room"))
            val day = o.optInt("day", 1).coerceIn(1, 7)
            val slot = o.optInt("slot", 1).coerceIn(1, 5)
            val weekExpr = o.optString("weekExpr", "1-20周").ifBlank { "1-20周" }
            val weeks = ScheduleManager.parseWeeksExpression(weekExpr)
            list.add(
                ScheduleManager.CourseItem(
                    name = name,
                    room = room,
                    teacher = teacher,
                    dayOfWeek = day,
                    startSlot = slot,
                    weeks = weeks,
                    weekLabel = weekExpr,
                    colorHex = palette[list.size % palette.size]
                )
            )
        }
        return list
    }

    private fun encodeBitmapToBase64(context: Context, uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri) ?: throw RuntimeException("无法读取图片")
        val bmp = BitmapFactory.decodeStream(input) ?: throw RuntimeException("图片解码失败")
        input.close()
        val maxDim = 1440
        val ratio = minOf(maxDim.toFloat() / bmp.width, maxDim.toFloat() / bmp.height, 1f)
        val scaled = if (ratio < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * ratio).toInt(), (bmp.height * ratio).toInt(), true)
        } else bmp
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }
}
