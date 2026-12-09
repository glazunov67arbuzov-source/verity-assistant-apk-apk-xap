package com.verity.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class AiResult(
    val replyText: String,
    val actions: JSONArray = JSONArray()
)

object AiClient {

    val PROVIDERS = listOf("Gemini", "OpenRouter", "Groq", "NVIDIA")

    val PRESET_MODELS = mapOf(
        "Gemini" to listOf("gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash"),
        "OpenRouter" to listOf("google/gemini-2.0-flash-exp:free", "meta-llama/llama-3.3-70b-instruct:free", "qwen/qwen-2.5-vl-72b-instruct:free"),
        "Groq" to listOf("llama-3.3-70b-versatile", "llama-3.2-11b-vision-preview", "mixtral-8x7b-32768"),
        "NVIDIA" to listOf("meta/llama-3.1-70b-instruct", "nvidia/llama-3.1-nemotron-70b-instruct")
    )

    private const val ACTION_PROTOCOL = """
Ты — Верити, экранный помощник на Android. Отвечай живо и кратко (1-3 предложения).
Если пользователь просит выполнить действие на телефоне (открыть приложение, нажать кнопку, написать текст/код в открытый редактор, нарисовать что-то в приложении вроде Ibis Paint, включить фонарик), верни СТРОГО JSON без markdown-обёртки:
{"say":"текст ответа","actions":[{"type":"..."}]}
Доступные actions:
- {"type":"open_app","name":"название приложения"}
- {"type":"tap","target":"текст кнопки","x":500,"y":800}
- {"type":"type","text":"текст или полный HTML/JS код для вставки"}
- {"type":"draw","shape":"smiley"} (shape: smiley, heart, star, house) или {"type":"draw","points":[[300,500],[500,300],[700,500]]}
- {"type":"flashlight","on":true}
Если действие не нужно — можно ответить обычным текстом или JSON с пустым actions.
"""

    fun ask(
        provider: String,
        model: String,
        apiKey: String,
        userPrompt: String,
        systemPrompt: String,
        screenSummary: String,
        screenshotBase64: String?
    ): AiResult {
        if (apiKey.isBlank()) {
            return AiResult("Укажите API-ключ ИИ в настройках Верити!")
        }

        val fullSystem = "$systemPrompt\n\n$ACTION_PROTOCOL"
        val userContent = buildString {
            append("Запрос пользователя: ").append(userPrompt)
            if (screenSummary.isNotBlank()) {
                append("\n\nЭлементы на экране сейчас:\n").append(screenSummary)
            }
        }

        val rawResponse = when (provider) {
            "Gemini" -> callGemini(model, apiKey, fullSystem, userContent, screenshotBase64)
            "OpenRouter" -> callOpenAiCompatible("https://openrouter.ai/api/v1/chat/completions", model, apiKey, fullSystem, userContent, screenshotBase64)
            "Groq" -> callOpenAiCompatible("https://api.groq.com/openai/v1/chat/completions", model, apiKey, fullSystem, userContent, null)
            "NVIDIA" -> callOpenAiCompatible("https://integrate.api.nvidia.com/v1/chat/completions", model, apiKey, fullSystem, userContent, null)
            else -> callGemini(model, apiKey, fullSystem, userContent, screenshotBase64)
        }

        return parseAiOutput(rawResponse)
    }

    private fun callGemini(
        model: String,
        apiKey: String,
        systemPrompt: String,
        userText: String,
        screenshotBase64: String?
    ): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
        val parts = JSONArray().put(JSONObject().put("text", userText))
        if (!screenshotBase64.isNullOrBlank()) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", "image/jpeg").put("data", screenshotBase64)
                )
            )
        }
        val payload = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))

        val resp = postJson(url, payload.toString(), emptyMap())
        val json = JSONObject(resp)
        if (json.has("error")) {
            return "Ошибка ИИ: " + json.getJSONObject("error").optString("message", "unknown")
        }
        return json.getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .optString("text", "Не понял ответ ИИ")
    }

    private fun callOpenAiCompatible(
        endpoint: String,
        model: String,
        apiKey: String,
        systemPrompt: String,
        userText: String,
        screenshotBase64: String?
    ): String {
        val url = URL(endpoint)
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))

        if (!screenshotBase64.isNullOrBlank()) {
            val contentArr = JSONArray()
                .put(JSONObject().put("type", "text").put("text", userText))
                .put(
                    JSONObject().put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$screenshotBase64"))
                )
            messages.put(JSONObject().put("role", "user").put("content", contentArr))
        } else {
            messages.put(JSONObject().put("role", "user").put("content", userText))
        }

        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)

        val resp = postJson(
            url,
            payload.toString(),
            mapOf("Authorization" to "Bearer $apiKey")
        )
        val json = JSONObject(resp)
        if (json.has("error")) {
            return "Ошибка ИИ: " + json.getJSONObject("error").optString("message", "unknown")
        }
        return json.getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .optString("content", "Пустой ответ")
    }

    private fun postJson(url: URL, body: String, extraHeaders: Map<String, String>): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 40000
            setRequestProperty("Content-Type", "application/json")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            doOutput = true
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val stream = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream) ?: return "{}"
        return BufferedReader(InputStreamReader(stream)).use { it.readText() }
    }

    private fun parseAiOutput(raw: String): AiResult {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return try {
            val obj = JSONObject(cleaned)
            AiResult(
                replyText = obj.optString("say", cleaned),
                actions = obj.optJSONArray("actions") ?: JSONArray()
            )
        } catch (_: Exception) {
            AiResult(cleaned)
        }
    }
}
