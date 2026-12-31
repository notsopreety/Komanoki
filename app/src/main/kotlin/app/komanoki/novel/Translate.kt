package app.komanoki.novel

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import app.komanoki.LocalContainer
import app.komanoki.data.Settings
import app.komanoki.ui.theme.LocalSettings
import eu.kanade.tachiyomi.network.awaitSuccess
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class Translator(val id: String, val name: String, val hint: String, val needsKey: Boolean = false, val needsUrl: Boolean = false, val url: String = "", val model: String = "")

/** Most AI services speak the same protocol, so one entry with an address covers them all. */
val Translators = listOf(
    Translator("google", "Google", "Free, no account"),
    Translator("deepl", "DeepL", "Free key from deepl.com", needsKey = true),
    Translator("libre", "LibreTranslate", "Your own or a public server", needsUrl = true, url = "https://libretranslate.com"),
    Translator("openai", "OpenAI", "Your API key", needsKey = true, url = "https://api.openai.com/v1", model = "gpt-4o-mini"),
    Translator("gemini", "Gemini", "Your API key", needsKey = true, url = "https://generativelanguage.googleapis.com/v1beta/openai", model = "gemini-2.0-flash"),
    Translator("deepseek", "DeepSeek", "Your API key", needsKey = true, url = "https://api.deepseek.com/v1", model = "deepseek-chat"),
    Translator("ollama", "Ollama", "A model on your own computer", needsUrl = true, url = "http://192.168.1.2:11434/v1", model = "llama3.2"),
    Translator("custom", "Other AI service", "Anything that speaks the OpenAI protocol", needsUrl = true, needsKey = true),
)

data class TranslatorSetup(val url: String, val key: String, val model: String)

class Translation(private val settings: Settings, private val prefs: SharedPreferences, private val dir: File, private val http: () -> OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val slow by lazy { http().newBuilder().callTimeout(3, TimeUnit.MINUTES).readTimeout(3, TimeUnit.MINUTES).build() }

    fun setup(t: Translator) = TranslatorSetup(prefs.getString("${t.id}.url", null) ?: t.url, prefs.getString("${t.id}.key", "").orEmpty(), prefs.getString("${t.id}.model", null) ?: t.model)
    fun save(t: Translator, s: TranslatorSetup) = prefs.edit { putString("${t.id}.url", s.url.trim().trimEnd('/')); putString("${t.id}.key", s.key.trim()); putString("${t.id}.model", s.model.trim()) }

    /** Translates paragraph by paragraph, so the text keeps its shape. Kept on the device afterwards. */
    suspend fun translate(chapterId: Long, paragraphs: List<String>): List<String> = withContext(Dispatchers.IO) {
        val s = settings.state.value
        val t = Translators.firstOrNull { it.id == s.translator } ?: Translators.first()
        val file = dir.apply { mkdirs() }.resolve("$chapterId-${t.id}-${s.translateTo}-${paragraphs.hashCode()}")
        runCatching { json.decodeFromString(ListSerializer(String.serializer()), file.readText()) }.getOrNull()?.takeIf { it.size == paragraphs.size }?.let { return@withContext it }
        val limit = if (t.id in setOf("google", "deepl", "libre")) 3500 else 6000
        val chunks = ArrayList<MutableList<String>>()
        paragraphs.forEach { p -> if (chunks.isEmpty() || chunks.last().sumOf { it.length } + p.length > limit) chunks += mutableListOf(p) else chunks.last() += p }
        val result = chunks.flatMap { chunk -> ask(t, chunk, s.translateTo).let { if (it.size == chunk.size) it else chunk.map { p -> ask(t, listOf(p), s.translateTo).joinToString(" ") } } }
        file.writeText(json.encodeToString(ListSerializer(String.serializer()), result))
        result
    }

    private suspend fun ask(t: Translator, lines: List<String>, to: String): List<String> {
        val setup = setup(t)
        if (t.needsKey && setup.key.isEmpty() && t.id != "custom") error("${t.name} needs a key. Add it in the novel reader settings")
        return when (t.id) {
            "google" -> {
                val form = FormBody.Builder().add("q", lines.joinToString("\n")).build()
                val r = send(Request.Builder().url("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$to&dt=t").post(form))
                (r as JsonArray)[0].jsonArray.joinToString("") { it.jsonArray[0].jsonPrimitive.contentOrNull.orEmpty() }.split('\n')
            }
            "deepl" -> {
                val host = if (setup.key.endsWith(":fx")) "api-free.deepl.com" else "api.deepl.com"
                val r = send(Request.Builder().url("https://$host/v2/translate").header("Authorization", "DeepL-Auth-Key ${setup.key}").post(body { putJsonArray("text") { lines.forEach { add(it) } }; put("target_lang", if (to == "en") "EN-US" else to.uppercase()) }))
                r.jsonObject["translations"]!!.jsonArray.map { it.jsonObject["text"]!!.jsonPrimitive.content }
            }
            "libre" -> {
                val r = send(Request.Builder().url("${setup.url}/translate").post(body { putJsonArray("q") { lines.forEach { add(it) } }; put("source", "auto"); put("target", to); put("format", "text"); if (setup.key.isNotEmpty()) put("api_key", setup.key) }))
                r.jsonObject["translatedText"]!!.jsonArray.map { it.jsonPrimitive.content }
            }
            else -> {
                val language = Locale.forLanguageTag(to).getDisplayLanguage(Locale.ENGLISH)
                val request = Request.Builder().url("${setup.url}/chat/completions").post(
                    body {
                        put("model", setup.model)
                        putJsonArray("messages") {
                            addJsonObject { put("role", "system"); put("content", "Translate this novel excerpt into $language. Keep names consistent and the tone literary. Each line starts with its number and a tab. Answer with the same numbered lines and nothing else.") }
                            addJsonObject { put("role", "user"); put("content", lines.mapIndexed { i, l -> "${i + 1}\t${l.replace('\n', ' ')}" }.joinToString("\n")) }
                        }
                    },
                )
                if (setup.key.isNotEmpty()) request.header("Authorization", "Bearer ${setup.key}")
                val text = send(request).jsonObject["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content
                val byNumber = text.lines().mapNotNull { Regex("""^\s*(\d+)[\t.) :]+(.*)$""").find(it)?.let { m -> m.groupValues[1].toInt() to m.groupValues[2] } }.toMap()
                if (lines.size == 1) listOf(byNumber[1] ?: text.trim()) else lines.indices.mapNotNull { byNumber[it + 1] }
            }
        }
    }

    private suspend fun send(request: Request.Builder): JsonElement = slow.newCall(request.build()).awaitSuccess().use { json.parseToJsonElement(it.body.string()) }
    private fun body(build: JsonObjectBuilder.() -> Unit) = buildJsonObject(build).toString().toRequestBody("application/json".toMediaType())
}

@Composable
fun TranslatorDetails() {
    val c = LocalContainer.current
    val t = Translators.firstOrNull { it.id == LocalSettings.current.translator } ?: return
    if (!t.needsKey && !t.needsUrl) return Text("Paragraphs you translate are sent to ${t.name}.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var s by remember(t.id) { mutableStateOf(c.translation.setup(t)) }
    fun set(new: TranslatorSetup) { s = new; c.translation.save(t, new) }
    Column(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp)) {
        if (t.needsUrl || t.model.isNotEmpty()) OutlinedTextField(s.url, { set(s.copy(url = it)) }, Modifier.fillMaxWidth(), label = { Text("Address") }, singleLine = true, shape = MaterialTheme.shapes.large)
        OutlinedTextField(s.key, { set(s.copy(key = it)) }, Modifier.fillMaxWidth(), label = { Text(if (t.needsKey) "API key" else "API key, if it needs one") }, singleLine = true, shape = MaterialTheme.shapes.large, visualTransformation = PasswordVisualTransformation())
        if (t.model.isNotEmpty() || t.id == "custom") OutlinedTextField(s.model, { set(s.copy(model = it)) }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true, shape = MaterialTheme.shapes.large)
        Text("Paragraphs you translate are sent to this service. The key stays on this device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
