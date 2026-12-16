package ir.example.soroushbot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private val Green = Color(0xFF168B63)
private val client = OkHttpClient.Builder().callTimeout(35, TimeUnit.SECONDS).build()

data class Chat(val id: String, val name: String, val messages: MutableList<String> = mutableListOf())

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Green)) { BotApp() } }
    }
}

@Composable
fun BotApp() {
    var token by remember { mutableStateOf("") }
    var connected by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Chat?>(null) }
    var draft by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    val chats = remember { mutableStateListOf<Chat>() }
    val scope = rememberCoroutineScope()
    var offset by remember { mutableLongStateOf(0L) }
    var polling by remember { mutableStateOf(false) }

    fun api(method: String, body: JSONObject? = null): JSONObject {
        val url = "https://api.splus.ir/bot${token.trim()}/$method"
        val req = Request.Builder().url(url).apply {
            if (body != null) post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            else get()
        }.build()
        client.newCall(req).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw Exception("HTTP ${response.code}: $text")
            return JSONObject(text)
        }
    }

    fun beginPolling() {
        if (polling) return
        polling = true
        scope.launch(Dispatchers.IO) {
            while (isActive && connected) {
                try {
                    val result = api("getUpdates", JSONObject().put("offset", offset).put("timeout", 20))
                    val updates = result.optJSONArray("result") ?: JSONArray()
                    for (i in 0 until updates.length()) {
                        val update = updates.getJSONObject(i)
                        offset = maxOf(offset, update.optLong("update_id") + 1)
                        val msg = update.optJSONObject("message") ?: update.optJSONObject("edited_message") ?: continue
                        val from = msg.optJSONObject("from") ?: JSONObject()
                        val chatObj = msg.optJSONObject("chat") ?: continue
                        val id = chatObj.opt("id")?.toString() ?: continue
                        val name = listOf(from.optString("first_name"), from.optString("last_name")).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "کاربر $id" }
                        val content = msg.optString("text").ifBlank { "[پیام غیرمتنی]" }
                        withContext(Dispatchers.Main) {
                            val existing = chats.firstOrNull { it.id == id }
                            val target = existing ?: Chat(id, name).also { chats.add(0, it) }
                            target.messages.add(content)
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) { error = e.message ?: "خطا در دریافت پیام" }
                    delay(2500)
                }
            }
            polling = false
        }
    }

    if (!connected) {
        Column(Modifier.fillMaxSize().background(Color(0xFFF4F7F6)).padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("مدیریت ربات سروش‌پلاس", style = MaterialTheme.typography.headlineSmall, color = Green)
            Spacer(Modifier.height(8.dp))
            Text("برای اتصال، توکن ربات را وارد کنید.")
            Spacer(Modifier.height(18.dp))
            OutlinedTextField(token, { token = it }, label = { Text("توکن ربات") }, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(), singleLine = true)
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                error = ""
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { api("getMe") }
                        connected = true
                        beginPolling()
                    } catch (e: Exception) { error = "اتصال ناموفق: ${e.message}" }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("اتصال به ربات") }
            Spacer(Modifier.height(12.dp))
            Text("توکن فقط روی همین دستگاه استفاده می‌شود. آن را با کسی به اشتراک نگذارید.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    } else if (selected == null) {
        Column(Modifier.fillMaxSize().background(Color(0xFFF5F7F6))) {
            Row(Modifier.fillMaxWidth().background(Green).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("گفتگوهای ربات", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { connected = false; token = "" }) { Text("خروج", color = Color.White) }
            }
            OutlinedTextField(search, { search = it }, leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text("جستجوی کاربران") }, modifier = Modifier.fillMaxWidth().padding(12.dp), singleLine = true)
            if (chats.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("هنوز پیامی دریافت نشده است.\nاز کاربران بخواهید ربات را Start کنند.", color = Color.Gray) }
            LazyColumn {
                items(chats.filter { it.name.contains(search, true) || it.id.contains(search) }) { chat ->
                    Row(Modifier.fillMaxWidth().clickable { selected = chat }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).background(Color(0xFFDCEFE8), CircleShape), contentAlignment = Alignment.Center) { Text(chat.name.take(1), color = Green) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(chat.name, style = MaterialTheme.typography.titleMedium)
                            Text(chat.messages.lastOrNull() ?: "گفتگو", color = Color.Gray, maxLines = 1)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    } else {
        val chat = selected!!
        Column(Modifier.fillMaxSize().background(Color(0xFFF3F6F4))) {
            Row(Modifier.fillMaxWidth().background(Green).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selected = null }) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
                Column {
                    Text(chat.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text("شناسه: ${chat.id}", color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall)
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(12.dp), reverseLayout = true) {
                items(chat.messages.asReversed()) { message ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Surface(color = Color.White, shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(message, Modifier.padding(12.dp))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(Color.White).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(draft, { draft = it }, modifier = Modifier.weight(1f), placeholder = { Text("پیام بنویسید...") }, maxLines = 4)
                IconButton(onClick = {
                    val text = draft.trim()
                    if (text.isNotEmpty()) scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                api("sendMessage", JSONObject().put("chat_id", chat.id).put("text", text))
                            }
                            chat.messages.add("شما: $text")
                            draft = ""
                        } catch (e: Exception) { error = "ارسال ناموفق: ${e.message}" }
                    }
                }) { Icon(Icons.Default.Send, null, tint = Green) }
            }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
        }
    }
}
