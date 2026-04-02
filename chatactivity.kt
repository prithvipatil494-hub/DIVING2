package com.example.helloworld

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

// ─── Chat data models ─────────────────────────────────────────────────────────

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isPending: Boolean = false,
    val readBy: List<String> = emptyList(),
    val type: String = "text",          // "text" or "image"
    val imageBase64: String = ""        // only for type == "image"
)

data class ChatConversation(
    val conversationId: String,
    val participants: List<String>,
    val names: Map<String, String>,
    val lastMessage: String,
    val lastTimestamp: Long,
    val unread: Map<String, Int>
)

// ─── HTTP helpers (chat-local) ────────────────────────────────────────────────

private fun chatHttpGetArray(path: String): JSONArray? = try {
    val conn = java.net.URL("$BACKEND$path").openConnection() as java.net.HttpURLConnection
    conn.connectTimeout = 10_000; conn.readTimeout = 10_000; conn.requestMethod = "GET"
    if (conn.responseCode == 200) JSONArray(conn.inputStream.bufferedReader().readText()) else null
} catch (_: Exception) { null }

private fun chatHttpPost(path: String, body: JSONObject): JSONObject? = try {
    val conn = java.net.URL("$BACKEND$path").openConnection() as java.net.HttpURLConnection
    conn.connectTimeout = 15_000; conn.readTimeout = 15_000  // longer timeout for image upload
    conn.requestMethod = "POST"; conn.doOutput = true
    conn.setRequestProperty("Content-Type", "application/json")
    java.io.OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
    if (conn.responseCode in 200..299)
        JSONObject(conn.inputStream.bufferedReader().readText()) else null
} catch (_: Exception) { null }

private fun chatHttpDelete(path: String): Boolean = try {
    val conn = java.net.URL("$BACKEND$path").openConnection() as java.net.HttpURLConnection
    conn.connectTimeout = 10_000; conn.readTimeout = 10_000; conn.requestMethod = "DELETE"
    conn.responseCode in 200..299
} catch (_: Exception) { false }

// ─── Image compression helper ─────────────────────────────────────────────────

fun compressImageForChat(ctx: Context, uri: Uri, maxPx: Int = 800, quality: Int = 72): String? {
    return try {
        val stream = ctx.contentResolver.openInputStream(uri) ?: return null
        val orig = BitmapFactory.decodeStream(stream)
        stream.close()
        if (orig == null) return null

        val scale = if (orig.width > orig.height)
            minOf(1f, maxPx.toFloat() / orig.width)
        else
            minOf(1f, maxPx.toFloat() / orig.height)

        val w = (orig.width * scale).toInt().coerceAtLeast(1)
        val h = (orig.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(orig, w, h, true)

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    } catch (_: Exception) { null }
}

fun compressBitmapForChat(bmp: Bitmap, maxPx: Int = 800, quality: Int = 72): String? = try {
    val scale = if (bmp.width > bmp.height)
        minOf(1f, maxPx.toFloat() / bmp.width)
    else
        minOf(1f, maxPx.toFloat() / bmp.height)

    val w = (bmp.width * scale).toInt().coerceAtLeast(1)
    val h = (bmp.height * scale).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)

    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
} catch (_: Exception) { null }

// ─── Create a temp URI for camera capture ─────────────────────────────────────

fun createImageCaptureUri(ctx: Context): Uri {
    val file = File(ctx.cacheDir, "chat_photo_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
}

// ─── JSON parsers ─────────────────────────────────────────────────────────────

fun parseConversations(arr: JSONArray): List<ChatConversation> {
    val list = mutableListOf<ChatConversation>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val participants = mutableListOf<String>()
        val pArr = o.optJSONArray("participants")
        if (pArr != null) for (j in 0 until pArr.length()) participants.add(pArr.getString(j))
        val names = mutableMapOf<String, String>()
        val namesObj = o.optJSONObject("names")
        namesObj?.keys()?.let { keys ->
            while (keys.hasNext()) {
                val k = keys.next() as String
                names[k] = namesObj.getString(k)
            }
        }
        val unread = mutableMapOf<String, Int>()
        val unreadObj = o.optJSONObject("unread")
        unreadObj?.keys()?.let { keys ->
            while (keys.hasNext()) {
                val k = keys.next() as String
                unread[k] = unreadObj.optInt(k, 0)
            }
        }
        list.add(
            ChatConversation(
                conversationId = o.optString("conversationId"),
                participants   = participants,
                names          = names,
                lastMessage    = EncryptionUtil.decrypt(o.optString("lastMessage", "")),
                lastTimestamp  = o.optLong("lastTimestamp", 0L),
                unread         = unread
            )
        )
    }
    return list
}

fun parseMessages(arr: JSONArray): List<ChatMessage> {
    val list = mutableListOf<ChatMessage>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val readBy = mutableListOf<String>()
        val readByArr = o.optJSONArray("readBy")
        if (readByArr != null) for (j in 0 until readByArr.length()) readBy.add(readByArr.getString(j))
        list.add(
            ChatMessage(
                id             = o.optString("_id", UUID.randomUUID().toString()),
                conversationId = o.optString("conversationId"),
                senderId       = o.optString("senderId"),
                senderName     = o.optString("senderName"),
                text           = EncryptionUtil.decrypt(o.optString("text")),
                timestamp      = o.optLong("timestamp", 0L),
                readBy         = readBy,
                type           = o.optString("type", "text"),
                imageBase64    = EncryptionUtil.decrypt(o.optString("imageBase64", ""))
            )
        )
    }
    return list
}

// ─── Helpers ──────────────────────────────────────────────────────────────────

fun makeConvId(a: String, b: String) = listOf(a, b).sorted().joinToString("__")

fun formatTimestamp(ts: Long): String {
    val now  = System.currentTimeMillis()
    val diff = now - ts
    val sdf  = when {
        diff < 86_400_000L  -> SimpleDateFormat("HH:mm",         Locale.getDefault())
        diff < 604_800_000L -> SimpleDateFormat("EEE HH:mm",     Locale.getDefault())
        else                -> SimpleDateFormat("dd MMM HH:mm",  Locale.getDefault())
    }
    return sdf.format(Date(ts))
}

// ─── Persistent "deleted for me" storage ─────────────────────────────────────
// Stores per-conversation deleted message IDs in SharedPreferences so they
// survive app restarts / screen re-opens.

private const val PREF_DELETED_PREFIX = "deleted_for_me_"

private fun loadDeletedForMe(ctx: Context, conversationId: String): Set<String> {
    val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val raw   = prefs.getString("$PREF_DELETED_PREFIX$conversationId", null) ?: return emptySet()
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { arr.getString(it) }.toSet()
    } catch (_: Exception) { emptySet() }
}

private fun saveDeletedForMe(ctx: Context, conversationId: String, ids: Set<String>) {
    val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val arr   = JSONArray().apply { ids.forEach { put(it) } }
    prefs.edit().putString("$PREF_DELETED_PREFIX$conversationId", arr.toString()).apply()
}

// ─── Local conversation + message cache ──────────────────────────────────────
// Conversations and messages are persisted to SharedPreferences so the UI can
// show content instantly on the next open without waiting for the network.

private const val PREF_CONVS_PREFIX = "chat_convs_"
private const val PREF_MSGS_PREFIX  = "chat_msgs_"
private const val MAX_CACHED_MSGS   = 40   // reduced from 120 to minimize SharedPreferences bloat

private fun convToJson(c: ChatConversation): JSONObject = JSONObject().apply {
    put("conversationId", c.conversationId)
    put("participants",   JSONArray(c.participants))
    put("lastMessage",    c.lastMessage)
    put("lastTimestamp",  c.lastTimestamp)
    val u = JSONObject(); c.unread.forEach { (k, v) -> u.put(k, v) }; put("unread", u)
    val n = JSONObject(); c.names.forEach  { (k, v) -> n.put(k, v) }; put("names", n)
}

private fun msgToJson(m: ChatMessage): JSONObject = JSONObject().apply {
    put("_id",            m.id)
    put("conversationId", m.conversationId)
    put("senderId",       m.senderId)
    put("senderName",     m.senderName)
    put("text",           m.text)
    put("timestamp",      m.timestamp)
    put("readBy",         JSONArray(m.readBy))
    put("type",           m.type)
    put("imageBase64",    "")  // stripped: don't store large images in SharedPreferences
}

private fun saveConversationsCache(ctx: Context, myTrackId: String, convs: List<ChatConversation>) {
    val arr = JSONArray().apply { convs.forEach { put(convToJson(it)) } }
    ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit().putString("$PREF_CONVS_PREFIX$myTrackId", arr.toString()).apply()
}

private fun loadConversationsCache(ctx: Context, myTrackId: String): List<ChatConversation> {
    val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString("$PREF_CONVS_PREFIX$myTrackId", null) ?: return emptyList()
    return try { parseConversations(JSONArray(raw)) } catch (_: Exception) { emptyList() }
}

private fun saveMessagesCache(ctx: Context, conversationId: String, msgs: List<ChatMessage>) {
    val toSave = (if (msgs.size > MAX_CACHED_MSGS) msgs.takeLast(MAX_CACHED_MSGS) else msgs)
        .filter { !it.isPending }
    val arr = JSONArray().apply { toSave.forEach { put(msgToJson(it)) } }
    ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit().putString("$PREF_MSGS_PREFIX$conversationId", arr.toString()).apply()
}

private fun loadMessagesCache(ctx: Context, conversationId: String): List<ChatMessage> {
    val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString("$PREF_MSGS_PREFIX$conversationId", null) ?: return emptyList()
    return try { parseMessages(JSONArray(raw)) } catch (_: Exception) { emptyList() }
}

// ─── Entry point ──────────────────────────────────────────────────────────────

@Composable
fun ChatEntryPoint(
    myTrackId: String,
    myName: String,
    myAvatarBase64: String = "",
    friendAvatars: Map<String, String> = emptyMap(),
    savedFriends: List<SavedFriend> = emptyList(),
    trackedIds: List<String>,
    friendLocations: Map<String, FriendLocation?> = emptyMap(),
    initialChatTrackId: String? = null,
    initialChatName: String? = null,
    onBack: () -> Unit
) {
    // Keep conversation state alive on tab switch — keys are stable so remember survives
    var openConvId   by remember { mutableStateOf<String?>(null) }
    var openFriendId by remember { mutableStateOf<String?>(null) }

    // React to external navigation requests (from notifications/contacts)
    LaunchedEffect(initialChatTrackId) {
        if (initialChatTrackId != null && initialChatTrackId != openFriendId) {
            openConvId   = makeConvId(myTrackId, initialChatTrackId)
            openFriendId = initialChatTrackId
        }
    }

    // Hardware back: conversation → list → exit chat
    BackHandler(enabled = openConvId != null) {
        openConvId = null; openFriendId = null
    }

    // Smooth crossfade between conversation list and open conversation
    val showConversation = openConvId != null && openFriendId != null
    Crossfade(
        targetState = showConversation,
        animationSpec = tween(220),
        label = "chatScreenSwitch"
    ) { inConversation ->
        if (inConversation && openConvId != null && openFriendId != null) {
            val friendId       = openFriendId!!
            val friendSaved    = savedFriends.find { it.trackId == friendId }
            val friendName     = friendSaved?.displayName?.ifBlank { friendId } ?: friendId
            val friendAvatar   = friendSaved?.avatarBase64 ?: ""
            val isFriendOnline = friendLocations[friendId]?.isRecent == true
            ChatConversationScreen(
                myTrackId          = myTrackId,
                myName             = myName,
                friendId           = friendId,
                friendName         = friendName,
                friendAvatarBase64 = friendAvatar,
                conversationId     = openConvId!!,
                contacts           = savedFriends,
                friendIsOnline     = isFriendOnline,
                onBack             = { openConvId = null; openFriendId = null }
            )
        } else {
            ChatListScreen(
                myTrackId    = myTrackId,
                trackedIds   = trackedIds,
                savedFriends = savedFriends,
                onOpenConv   = { convId, fId -> openConvId = convId; openFriendId = fId },
                onBack       = onBack
            )
        }
    }
}

// ─── Conversation list ────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    myTrackId: String,
    trackedIds: List<String>,
    savedFriends: List<SavedFriend> = emptyList(),      // FIX: added missing param
    onOpenConv: (String, String) -> Unit,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    // Load from local cache immediately — user sees conversations with zero wait
    var serverConvs by remember { mutableStateOf(loadConversationsCache(ctx, myTrackId)) }
    var isLoading   by remember { mutableStateOf(serverConvs.isEmpty()) }
    var fetchFailed by remember { mutableStateOf(false) }

    LaunchedEffect(myTrackId) {
        while (true) {
            val result = withContext(Dispatchers.IO) {
                try { chatHttpGetArray("/api/chat/conversations/$myTrackId")?.let { parseConversations(it) } }
                catch (_: Exception) { null }
            }
            if (result != null) {
                isLoading = false; fetchFailed = false
                // Only recompose + re-save if something actually changed
                val changed = result.size != serverConvs.size ||
                    result.any { n ->
                        val old = serverConvs.find { it.conversationId == n.conversationId }
                        old == null || old.lastTimestamp != n.lastTimestamp || old.unread != n.unread
                    }
                if (changed) {
                    serverConvs = result
                    withContext(Dispatchers.IO) { saveConversationsCache(ctx, myTrackId, result) }
                }
            } else { fetchFailed = isLoading }
            delay(5_000L)
        }
    }

    val allFriendIds = remember(trackedIds, serverConvs) {
        val fromServer = serverConvs.flatMap { it.participants }.filter { it != myTrackId }
        (trackedIds + fromServer).distinct()
    }

    var chatSearchQuery by remember { mutableStateOf("") }
    var longPressedFriendId by remember { mutableStateOf<String?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Delete conversation dialog
    if (showDeleteDialog && longPressedFriendId != null) {
        val deleteFriendId = longPressedFriendId!!
        val deleteName = savedFriends.find { it.trackId == deleteFriendId }?.displayName?.ifBlank { deleteFriendId } ?: deleteFriendId
        androidx.compose.ui.window.Dialog(onDismissRequest = { showDeleteDialog = false; longPressedFriendId = null }) {
            Surface(shape = RoundedCornerShape(20.dp), color = DarkCard, border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorderLight)) {
                Column(Modifier.padding(24.dp)) {
                    Text("Delete Conversation", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = TextOnDark)
                    Spacer(Modifier.height(8.dp))
                    Text("Delete all messages with $deleteName?", fontSize = 14.sp, color = TextOnDarkMuted)
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp)).background(DarkCardAlt)
                            .clickable { showDeleteDialog = false; longPressedFriendId = null }, Alignment.Center) {
                            Text("Cancel", color = TextOnDarkMuted, fontWeight = FontWeight.SemiBold)
                        }
                        Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFFF4757).copy(0.15f))
                            .border(1.dp, Color(0xFFFF4757).copy(0.5f), RoundedCornerShape(12.dp))
                            .clickable {
                                val convId = makeConvId(myTrackId, deleteFriendId)
                                scope.launch(Dispatchers.IO) {
                                    try { chatHttpDelete("/api/chat/messages/$convId") } catch (_: Exception) {}
                                    saveMessagesCache(ctx, convId, emptyList())
                                }
                                serverConvs = serverConvs.filter { it.conversationId != convId }
                                showDeleteDialog = false; longPressedFriendId = null
                            }, Alignment.Center) {
                            Text("Delete", color = Color(0xFFFF4757), fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            // Sticky header with search — sky blue background
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = EmeraldGreen,
            ) {
                Column(Modifier.padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                        }
                        Text("Messages", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Color.White, modifier = Modifier.weight(1f))
                        if (isLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = chatSearchQuery,
                        onValueChange = { chatSearchQuery = it },
                        placeholder = { Text("Search conversations...", color = Color.White.copy(0.7f), fontSize = 14.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = Color.White.copy(0.7f), modifier = Modifier.size(20.dp)) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.White.copy(0.5f), unfocusedBorderColor = Color.White.copy(0.3f),
                            focusedContainerColor = Color.White.copy(0.15f), unfocusedContainerColor = Color.White.copy(0.1f),
                            focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White
                        ),
                        singleLine = true
                    )
                }
            }

            if (isLoading && allFriendIds.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(top = 16.dp)) {
                    repeat(5) { ChatRowSkeleton() }
                }
            } else if (allFriendIds.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(80.dp).clip(CircleShape)
                                .background(Brush.linearGradient(listOf(EmeraldDeep.copy(0.3f), EmeraldGreen.copy(0.3f)))),
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(38.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("No conversations yet", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = TextOnDark)
                        Spacer(Modifier.height(6.dp))
                        Text("Add a friend to start chatting", fontSize = 13.sp, color = TextOnDarkMuted)
                    }
                }
            } else {
                // Compute directly (no remember) so search reacts immediately to every keystroke
                val q = chatSearchQuery.trim()
                val filteredIds = if (q.isBlank()) allFriendIds
                    else allFriendIds.filter { fId ->
                        val sf = savedFriends.find { it.trackId == fId }
                        val name = sf?.displayName?.ifBlank { fId } ?: fId
                        val convId = makeConvId(myTrackId, fId)
                        val lastMsg = serverConvs.find { it.conversationId == convId }?.lastMessage ?: ""
                        name.contains(q, ignoreCase = true) ||
                        fId.contains(q, ignoreCase = true) ||
                        lastMsg.contains(q, ignoreCase = true)
                    }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(filteredIds, key = { it }) { friendId ->
                        val convId      = makeConvId(myTrackId, friendId)
                        val conv        = serverConvs.find { it.conversationId == convId }
                        val unreadCount = conv?.unread?.get(myTrackId) ?: 0
                        val colorIndex  = trackedIds.indexOf(friendId).takeIf { it >= 0 } ?: (friendId.hashCode().and(0x7FFFFFFF) % FriendColors.size)
                        val sf = savedFriends.find { it.trackId == friendId }
                        val displayName = sf?.displayName?.ifBlank { friendId } ?: friendId
                        val avatarBase64 = sf?.avatarBase64 ?: ""
                        val recentlyActive = conv != null && conv.lastTimestamp > 0L &&
                                (System.currentTimeMillis() - conv.lastTimestamp) < 5 * 60 * 1000L
                        DarkConversationRow(
                            friendId         = friendId,
                            displayName      = displayName,
                            conv             = conv,
                            colorIndex       = colorIndex,
                            unreadCount      = unreadCount,
                            avatarBase64     = avatarBase64,
                            isRecentlyActive = recentlyActive,
                            onClick          = { onOpenConv(convId, friendId) },
                            onLongPress      = { longPressedFriendId = friendId; showDeleteDialog = true }
                        )
                    }
                }
            }
        }
    }
}

// ─── Skeleton loading row ─────────────────────────────────────────────────────

@Composable
private fun ChatRowSkeleton() {
    val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.3f, targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ), label = "alpha"
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(DarkCard.copy(alpha = alpha)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(0.55f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(DarkCard.copy(alpha = alpha)))
            Box(Modifier.fillMaxWidth(0.75f).height(11.dp).clip(RoundedCornerShape(4.dp)).background(DarkCard.copy(alpha = alpha * 0.6f)))
        }
    }
}

// ─── Conversation row ─────────────────────────────────────────────────────────

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun DarkConversationRow(
    friendId: String,
    displayName: String = friendId,
    conv: ChatConversation?,
    colorIndex: Int,
    unreadCount: Int,
    avatarBase64: String = "",
    isRecentlyActive: Boolean = false,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null
) {
    val hasUnread   = unreadCount > 0
    val rawLast     = conv?.lastMessage ?: ""
    val isPhoto     = rawLast == "__image__"
    val preview     = when {
        isPhoto          -> null
        rawLast.isEmpty() -> if (conv == null) "Tap to start chatting" else null
        else             -> rawLast
    }
    val avatarBitmap = remember(avatarBase64) {
        if (avatarBase64.isNotBlank()) base64ToBitmap(avatarBase64) else null
    }
    val initial = (displayName.firstOrNull()?.toString()?.uppercase() ?: friendId.firstOrNull()?.toString()?.uppercase() ?: "?")
    val ringColors = listOf(
        Color(0xFF0EA5E9), Color(0xFF2979FF), Color(0xFFAA00FF),
        Color(0xFFFF6D00), Color(0xFFD50000)
    )
    val ringColor = ringColors[colorIndex % ringColors.size]

    Column(modifier = Modifier.fillMaxWidth().combinedClickable(
        onClick = { onClick() },
        onLongClick = { onLongPress?.invoke() }
    )) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Life360-style avatar: white outer ring + colored accent + online dot
            Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(58.dp).clip(CircleShape).background(Color.White),
                    Alignment.Center
                ) {}
                Box(
                    Modifier.size(52.dp).clip(CircleShape)
                        .background(ringColor.copy(alpha = 0.85f)),
                    Alignment.Center
                ) {
                    Box(
                        Modifier.size(46.dp).clip(CircleShape)
                            .background(if (avatarBitmap != null) Color.Transparent else ringColor.copy(0.6f)),
                        Alignment.Center
                    ) {
                        if (avatarBitmap != null) {
                            androidx.compose.foundation.Image(
                                bitmap = avatarBitmap.asImageBitmap(), contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape)
                            )
                        } else {
                            Text(initial, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                        }
                    }
                }
                // Online indicator dot (React chats-view.tsx style)
                if (isRecentlyActive) {
                    Box(
                        Modifier.size(14.dp).align(Alignment.BottomEnd)
                            .clip(CircleShape).background(GreenOnline)
                            .border(2.dp, DarkCard, CircleShape)
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        displayName,
                        fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextOnDark,
                        modifier = Modifier.weight(1f), maxLines = 1
                    )
                    if (conv != null && conv.lastTimestamp > 0L)
                        Text(
                            formatTimestamp(conv.lastTimestamp),
                            fontSize = 11.sp,
                            color = if (hasUnread) EmeraldGreen else TextOnDarkMuted,
                            fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal
                        )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isPhoto) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = if (hasUnread) EmeraldGreen else TextOnDarkMuted, modifier = Modifier.size(13.dp))
                            Text("Photo", fontSize = 13.sp, color = if (hasUnread) EmeraldGreen else TextOnDarkMuted,
                                fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    } else {
                        Text(
                            preview ?: "", fontSize = 13.sp,
                            color = if (hasUnread) TextOnDark.copy(0.9f) else TextOnDarkMuted,
                            fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, modifier = Modifier.weight(1f)
                        )
                    }
                    if (hasUnread) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.defaultMinSize(minWidth = 22.dp).height(22.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(EmeraldGreen),
                            Alignment.Center
                        ) {
                            Text(
                                if (unreadCount > 99) "99+" else "$unreadCount",
                                fontSize = 10.sp, color = DarkBg, fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 5.dp)
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = 88.dp).height(0.5.dp).background(DarkBorderLight.copy(alpha = 0.6f)))
    }
}

// ─── Image attachment picker state ────────────────────────────────────────────

private data class ImageAttachmentState(
    val openGallery: () -> Unit,
    val openCamera: () -> Unit,
    val hasCameraPermission: Boolean
)

@Composable
private fun rememberImageAttachmentState(
    onImageReady: (String) -> Unit
): ImageAttachmentState {
    val ctx   = LocalContext.current
    val scope = rememberCoroutineScope()

    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val b64 = compressImageForChat(ctx, uri)
            if (b64 != null) withContext(Dispatchers.Main) { onImageReady(b64) }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (!success) return@rememberLauncherForActivityResult
        val uri = cameraUri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val b64 = compressImageForChat(ctx, uri)
            if (b64 != null) withContext(Dispatchers.Main) { onImageReady(b64) }
        }
    }

    var hasCamPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCamPerm = granted
        if (granted) {
            val uri = createImageCaptureUri(ctx)
            cameraUri = uri
            cameraLauncher.launch(uri)
        }
    }

    val openGallery: () -> Unit = { galleryLauncher.launch("image/*") }

    val openCamera: () -> Unit = {
        if (hasCamPerm) {
            val uri = createImageCaptureUri(ctx)
            cameraUri = uri
            cameraLauncher.launch(uri)
        } else {
            camPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    return ImageAttachmentState(openGallery, openCamera, hasCamPerm)
}

// ─── Attachment source picker dialog ─────────────────────────────────────────

@Composable
private fun AttachmentSourceDialog(
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = DarkCard, modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorderLight)) {
            Column(Modifier.padding(24.dp)) {
                Text("Share Media", fontWeight = FontWeight.Black, fontSize = 20.sp, color = TextOnDark)
                Spacer(Modifier.height(6.dp))
                Text("Choose a source", fontSize = 13.sp, color = TextOnDarkMuted)
                Spacer(Modifier.height(20.dp))

                Row(modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(DarkCardAlt)
                    .border(1.dp, DarkBorderLight, RoundedCornerShape(16.dp))
                    .clickable { onDismiss(); onCamera() }
                    .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(EmeraldDeep, EmeraldGreen))), Alignment.Center) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, tint = DarkBg, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Camera", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TextOnDark)
                        Text("Take a new photo", fontSize = 12.sp, color = TextOnDarkMuted)
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(DarkCardAlt)
                    .border(1.dp, DarkBorderLight, RoundedCornerShape(16.dp))
                    .clickable { onDismiss(); onGallery() }
                    .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFF6C63FF), Color(0xFF9C27B0)))), Alignment.Center) {
                        Icon(Icons.Default.Image, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Gallery", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TextOnDark)
                        Text("Pick from your photos", fontSize = 12.sp, color = TextOnDarkMuted)
                    }
                }

                Spacer(Modifier.height(20.dp))
                Box(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp))
                    .background(DarkCardAlt)
                    .border(1.dp, DarkBorderLight, RoundedCornerShape(16.dp))
                    .clickable { onDismiss() }, Alignment.Center) {
                    Text("Cancel", color = TextOnDarkMuted, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ─── Image preview before send ────────────────────────────────────────────────

@Composable
private fun ImagePreviewBar(
    base64: String,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    isSending: Boolean
) {
    val bitmap = remember(base64) { base64ToBitmap(base64) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color    = DarkCard,
        border   = androidx.compose.foundation.BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.3f))
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (bitmap != null) {
                androidx.compose.foundation.Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Photo ready to send", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextOnDark)
                Text("Tap send or cancel", fontSize = 11.sp, color = TextOnDarkMuted)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(36.dp).clip(CircleShape).background(DarkCardAlt).clickable { onCancel() }, Alignment.Center) {
                Icon(Icons.Default.Close, contentDescription = "Cancel", tint = TextOnDarkMuted, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(EmeraldDeep, EmeraldGreen)))
                .clickable(enabled = !isSending) { onSend() }, Alignment.Center) {
                if (isSending) CircularProgressIndicator(Modifier.size(18.dp), color = DarkBg, strokeWidth = 2.dp)
                else Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = DarkBg, modifier = Modifier.size(16.dp))
            }
        }
    }
}

// ─── Conversation screen ──────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChatConversationScreen(
    myTrackId: String,
    myName: String,
    friendId: String,
    friendName: String = friendId,
    friendAvatarBase64: String = "",
    conversationId: String,
    contacts: List<SavedFriend> = emptyList(),
    friendIsOnline: Boolean = false,
    onBack: () -> Unit
) {
    val ctx       = LocalContext.current
    val scope     = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current

    // Load cache synchronously on first composition — with MAX_CACHED_MSGS = 40 and images
    // stripped, this is ~5ms and guarantees zero skeleton flash
    val initialCache = remember(conversationId) {
        loadMessagesCache(ctx, conversationId) to loadDeletedForMe(ctx, conversationId)
    }

    var serverMessages  by remember { mutableStateOf(initialCache.first) }
    var pendingMessages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var deletedForMeIds by remember { mutableStateOf(initialCache.second) }

    var inputText       by remember { mutableStateOf("") }
    var isSending       by remember { mutableStateOf(false) }
    var sendError       by remember { mutableStateOf<String?>(null) }
    // Only show skeleton loading if cache was truly empty on first open
    var isLoadingMsgs   by remember { mutableStateOf(initialCache.first.isEmpty()) }
    var serverOnline    by remember { mutableStateOf(true) }
    var showClearDialog by remember { mutableStateOf(false) }

    var pendingImageBase64  by remember { mutableStateOf<String?>(null) }
    var showAttachPicker    by remember { mutableStateOf(false) }
    var selectedMsg     by remember { mutableStateOf<ChatMessage?>(null) }
    var showMsgMenu     by remember { mutableStateOf(false) }
    var showForwardDlg  by remember { mutableStateOf(false) }

    var viewingImage by remember { mutableStateOf<String?>(null) }

    val allMessages = remember(serverMessages, pendingMessages, deletedForMeIds) {
        val serverIds = serverMessages.map { it.id }.toSet()
        val filtered  = pendingMessages.filter { p ->
            p.id !in serverIds && p.id !in deletedForMeIds
        }
        (serverMessages + filtered)
            .filter { it.id !in deletedForMeIds }
            .sortedBy { it.timestamp }
    }

    val attachState = rememberImageAttachmentState { base64 ->
        pendingImageBase64 = base64
    }
    val openGallery = attachState.openGallery
    val openCamera  = attachState.openCamera

    // FIX 2: Stable message IDs key — prevents scroll reset on readBy updates
    // Only derive new list when message IDs actually change, not when readBy flips
    val messageIds = remember(allMessages) { allMessages.map { it.id } }
    val reversedMessages = remember(messageIds) { allMessages.asReversed() }

    // FIX 3: Correct scroll trigger — keyed on last ID only
    // This prevents readBy polling updates from ripping scroll position to bottom mid-scroll
    // Only genuinely new messages at the end trigger auto-scroll
    // Enables free scroll to previous messages without fight from readBy updates
    val lastMessageId = messageIds.lastOrNull()
    LaunchedEffect(lastMessageId) {
        if (lastMessageId != null && listState.firstVisibleItemIndex <= 3) {
            listState.animateScrollToItem(0)
        }
    }

    // Polling + read receipt
    LaunchedEffect(conversationId) {
        scope.launch(Dispatchers.IO) {
            chatHttpPost("/api/chat/read", JSONObject().apply {
                put("conversationId", conversationId); put("trackId", myTrackId)
            })
        }
        var firstPoll = true
        while (true) {
            // First poll: full fetch (syncs readBy for cached msgs)
            // Subsequent polls: only fetch messages newer than our latest timestamp
            val lastKnownTs = serverMessages.maxOfOrNull { it.timestamp } ?: 0L
            val path = if (firstPoll || lastKnownTs == 0L)
                "/api/chat/messages/$conversationId"
            else
                "/api/chat/messages/$conversationId?since=$lastKnownTs"

            val fetchedMsgs = withContext(Dispatchers.IO) {
                try { chatHttpGetArray(path)?.let { parseMessages(it) } }
                catch (_: Exception) { null }
            }
            if (fetchedMsgs != null) {
                isLoadingMsgs = false; serverOnline = true
                val merged = if (firstPoll) {
                    // Full replace on first poll
                    fetchedMsgs
                } else {
                    // Merge: append new messages, update readBy on existing
                    val existingIds = serverMessages.map { it.id }.toSet()
                    val updated = serverMessages.map { old ->
                        fetchedMsgs.find { it.id == old.id }?.copy(isPending = false) ?: old
                    }
                    val newOnly = fetchedMsgs.filter { it.id !in existingIds }
                    (updated + newOnly).sortedBy { it.timestamp }
                }
                firstPoll = false
                val filtered = merged.filter { it.id !in deletedForMeIds }
                
                // FIX 1: Split update condition to avoid scroll reset on readBy-only changes
                val hasNewMessages = filtered.size != serverMessages.size ||
                    filtered.lastOrNull()?.id != serverMessages.lastOrNull()?.id

                val hasReadByChange = !hasNewMessages && filtered.any { n ->
                    serverMessages.find { it.id == n.id }?.readBy != n.readBy
                }

                if (hasNewMessages || hasReadByChange) {
                    serverMessages = filtered
                    // Only save to cache on new messages, not on every readBy tick
                    if (hasNewMessages) {
                        scope.launch(Dispatchers.IO) { saveMessagesCache(ctx, conversationId, filtered) }
                    }
                }
                pendingMessages = pendingMessages.filter { p ->
                    fetchedMsgs.none { s -> s.senderId == p.senderId && s.text == p.text && kotlin.math.abs(s.timestamp - p.timestamp) < 30_000L }
                }
            } else serverOnline = false
            delay(2_000L)
        }
    }

    fun sendTextMessage() {
        val text = inputText.trim()
        if (text.isBlank()) return

        val optimistic = ChatMessage(
            id = "pending-${UUID.randomUUID()}", conversationId = conversationId,
            senderId = myTrackId, senderName = myName, text = text,
            timestamp = System.currentTimeMillis(), isPending = true
        )
        pendingMessages = pendingMessages + optimistic
        inputText = ""; sendError = null

        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                chatHttpPost("/api/chat/send", JSONObject().apply {
                    put("conversationId", conversationId); put("senderId", myTrackId)
                    put("senderName", myName); put("receiverId", friendId); put("receiverName", friendName)
                    put("text", EncryptionUtil.encrypt(text)); put("type", "text")
                }) != null
            }
            if (!ok) { pendingMessages = pendingMessages.filter { it.id != optimistic.id }; inputText = text; sendError = "Failed to send — check connection" }
            else {
                scope.launch(Dispatchers.IO) { chatHttpPost("/api/chat/read", JSONObject().apply { put("conversationId", conversationId); put("trackId", myTrackId) }) }
            }
        }
    }

    fun sendImageMessage(base64: String) {
        if (isSending) return
        isSending = true; sendError = null

        val optimistic = ChatMessage(
            id = "pending-${UUID.randomUUID()}", conversationId = conversationId,
            senderId = myTrackId, senderName = myName, text = "__image__",
            timestamp = System.currentTimeMillis(), isPending = true,
            type = "image", imageBase64 = base64
        )
        pendingMessages = pendingMessages + optimistic

        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                chatHttpPost("/api/chat/send", JSONObject().apply {
                    put("conversationId", conversationId); put("senderId", myTrackId)
                    put("senderName", myName); put("receiverId", friendId); put("receiverName", friendName)
                    put("text", EncryptionUtil.encrypt("__image__")); put("type", "image"); put("imageBase64", EncryptionUtil.encrypt(base64))
                }) != null
            }
            isSending = false
            if (!ok) {
                pendingMessages = pendingMessages.filter { it.id != optimistic.id }
                sendError = "Failed to send photo — check connection"
            }
        }
    }

    fun clearChat() {
        scope.launch {
            withContext(Dispatchers.IO) {
                chatHttpDelete("/api/chat/messages/$conversationId")
                saveMessagesCache(ctx, conversationId, emptyList())
                saveDeletedForMe(ctx, conversationId, emptySet())
            }
            serverMessages = emptyList(); pendingMessages = emptyList()
            deletedForMeIds = emptySet()
        }
    }

    fun deleteForEveryone(msg: ChatMessage) {
        val updated = serverMessages.filter { it.id != msg.id }
        serverMessages  = updated
        pendingMessages = pendingMessages.filter { it.id != msg.id }
        scope.launch(Dispatchers.IO) { saveMessagesCache(ctx, conversationId, updated) }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { chatHttpDelete("/api/chat/message/${msg.id}") }
            if (!ok) {
                val msgs = withContext(Dispatchers.IO) {
                    try { chatHttpGetArray("/api/chat/messages/$conversationId")?.let { parseMessages(it) } } catch (_: Exception) { null }
                }
                if (msgs != null) {
                    val synced = msgs.filter { it.id !in deletedForMeIds }
                    serverMessages = synced
                    scope.launch(Dispatchers.IO) { saveMessagesCache(ctx, conversationId, synced) }
                }
            }
        }
    }

    // FIX: persist deletion so it survives screen re-opens
    fun deleteForMe(msg: ChatMessage) {
        val updatedDeleted = deletedForMeIds + msg.id
        deletedForMeIds = updatedDeleted
        val updatedMsgs = serverMessages.filter { it.id != msg.id }
        serverMessages = updatedMsgs
        scope.launch(Dispatchers.IO) {
            saveDeletedForMe(ctx, conversationId, updatedDeleted)
            saveMessagesCache(ctx, conversationId, updatedMsgs)
        }
    }

    if (showAttachPicker) {
        AttachmentSourceDialog(
            onGallery = { openGallery() },
            onCamera  = { openCamera() },
            onDismiss = { showAttachPicker = false }
        )
    }

    if (showForwardDlg && selectedMsg != null) {
        ForwardDialog(
            msg       = selectedMsg!!,
            myTrackId = myTrackId,
            myName    = myName,
            contacts  = contacts.filter { it.trackId != friendId },
            onDismiss = { showForwardDlg = false; selectedMsg = null }
        )
    }

    if (viewingImage != null) {
        FullScreenImageViewer(base64 = viewingImage!!, onDismiss = { viewingImage = null })
    }

    if (showMsgMenu && selectedMsg != null) {
        val msg = selectedMsg!!
        val isMe = msg.senderId == myTrackId
        Dialog(onDismissRequest = { showMsgMenu = false; selectedMsg = null }) {
            Surface(shape = RoundedCornerShape(4.dp), color = DarkCard, modifier = Modifier.fillMaxWidth()) {
                Column {
                    Box(Modifier.fillMaxWidth().background(DarkCardAlt).padding(horizontal = 20.dp, vertical = 13.dp)) {
                        if (msg.type == "image") {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Image, contentDescription = null, tint = TextOnDarkMuted, modifier = Modifier.size(14.dp))
                                Text("Photo", fontSize = 13.sp, color = TextOnDarkMuted)
                            }
                        } else {
                            Text(msg.text, fontSize = 13.sp, color = TextOnDarkMuted, lineHeight = 20.sp, maxLines = 4)
                        }
                    }
                    if (msg.type == "image" && msg.imageBase64.isNotBlank()) {
                        WaMenuItem("View photo") { viewingImage = msg.imageBase64; showMsgMenu = false; selectedMsg = null }
                    }
                    if (msg.type == "text") {
                        WaMenuItem("Copy") { clipboard.setText(AnnotatedString(msg.text)); showMsgMenu = false; selectedMsg = null }
                    }
                    if (contacts.isNotEmpty()) {
                        WaMenuItem("Forward") { showForwardDlg = true; showMsgMenu = false }
                    }
                    if (isMe) {
                        WaMenuItem("Delete for me") { deleteForMe(msg); showMsgMenu = false; selectedMsg = null }
                        WaMenuItem("Delete for everyone", textColor = RedRecord) { deleteForEveryone(msg); showMsgMenu = false; selectedMsg = null }
                    } else {
                        WaMenuItem("Delete for me") { deleteForMe(msg); showMsgMenu = false; selectedMsg = null }
                    }
                    WaMenuItemLast("Cancel", textColor = TextOnDarkMuted) { showMsgMenu = false; selectedMsg = null }
                }
            }
        }
    }

    if (showClearDialog) {
        DarkClearChatDialog(friendId = friendName, onConfirm = { showClearDialog = false; clearChat() }, onDismiss = { showClearDialog = false })
    }

    Scaffold(
        topBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DarkCard,
                border = androidx.compose.foundation.BorderStroke(0.5.dp, DarkBorderLight)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = EmeraldGreen)
                    }
                    run {
                        val avatarBmp = remember(friendAvatarBase64) {
                            if (friendAvatarBase64.isNotBlank()) base64ToBitmap(friendAvatarBase64) else null
                        }
                        // Life360-style layered avatar
                        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(46.dp).clip(CircleShape).background(Color.White), Alignment.Center) {}
                            Box(Modifier.size(42.dp).clip(CircleShape).background(EmeraldGreen.copy(0.85f)), Alignment.Center) {
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape)
                                        .background(if (avatarBmp != null) Color.Transparent else EmeraldDeep),
                                    Alignment.Center
                                ) {
                                    if (avatarBmp != null) {
                                        androidx.compose.foundation.Image(
                                            bitmap = avatarBmp.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize().clip(CircleShape)
                                        )
                                    } else {
                                        Text(friendName.firstOrNull()?.toString()?.uppercase() ?: "?",
                                            fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                                    }
                                }
                            }
                            // Online dot — only if friend is actually online in the app
                            if (friendIsOnline) {
                                Box(
                                    Modifier.size(12.dp).align(Alignment.BottomEnd)
                                        .clip(CircleShape).background(GreenOnline)
                                        .border(1.5.dp, DarkSurface, CircleShape)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(friendName, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextOnDark)
                        Text(
                            if (friendIsOnline) "online" else "offline",
                            fontSize = 11.sp,
                            color = if (friendIsOnline) GreenOnline.copy(0.8f) else TextOnDarkMuted
                        )
                    }
                    TextButton(onClick = { showClearDialog = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Clear", fontSize = 13.sp, color = RedRecord.copy(alpha = 0.8f), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        containerColor = DarkBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Surface(
                color          = Color(0xFF070B15),
                shadowElevation = 16.dp,
                border         = androidx.compose.foundation.BorderStroke(0.5.dp, DarkBorderLight)
            ) {
                Column {
                    AnimatedVisibility(
                        visible = pendingImageBase64 != null,
                        enter   = slideInVertically(tween(200)) { it } + fadeIn(tween(200)),
                        exit    = slideOutVertically(tween(180)) { it } + fadeOut(tween(180))
                    ) {
                        if (pendingImageBase64 != null) {
                            ImagePreviewBar(
                                base64    = pendingImageBase64!!,
                                isSending = isSending,
                                onSend    = { val b64 = pendingImageBase64!!; pendingImageBase64 = null; sendImageMessage(b64) },
                                onCancel  = { pendingImageBase64 = null }
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = sendError != null,
                        enter   = slideInVertically(tween(200)) { it } + fadeIn(tween(200)),
                        exit    = slideOutVertically(tween(180)) { it } + fadeOut(tween(180))
                    ) {
                        Row(
                            Modifier.fillMaxWidth().background(RedRecord.copy(0.10f)).padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, null, tint = RedRecord, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(sendError ?: "", fontSize = 12.sp, color = RedRecord, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            IconButton(onClick = { sendError = null }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, null, tint = TextOnDarkMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // ── Input row ────────────────────────────────────────────
                    val canSend = inputText.isNotBlank()
                    val sendScale by animateFloatAsState(
                        targetValue   = if (canSend) 1f else 0.82f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                        label         = "sendBtnScale"
                    )

                    Row(
                        Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        // Quick camera
                        Box(
                            Modifier.size(42.dp).clip(CircleShape)
                                .background(DarkCardAlt)
                                .border(1.dp, DarkBorderLight, CircleShape)
                                .clickable { openCamera() },
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.CameraAlt, null, tint = TextOnDarkMuted, modifier = Modifier.size(19.dp))
                        }

                        Spacer(Modifier.width(5.dp))

                        // Attach file
                        Box(
                            Modifier.size(42.dp).clip(CircleShape)
                                .background(EmeraldGreen.copy(0.10f))
                                .border(1.dp, EmeraldGreen.copy(0.25f), CircleShape)
                                .clickable { showAttachPicker = true },
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.AttachFile, null, tint = EmeraldGreen, modifier = Modifier.size(19.dp))
                        }

                        Spacer(Modifier.width(8.dp))

                        // Pill-shaped input field
                        OutlinedTextField(
                            value         = inputText,
                            onValueChange = { inputText = it; sendError = null },
                            placeholder   = { Text("Message…", color = TextOnDarkMuted, fontSize = 14.sp, fontWeight = FontWeight.Normal) },
                            modifier      = Modifier.weight(1f),
                            shape         = RoundedCornerShape(26.dp),
                            colors        = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor      = EmeraldGreen.copy(0.55f),
                                unfocusedBorderColor    = DarkBorderLight,
                                focusedContainerColor   = Color(0xFF0D1520),
                                unfocusedContainerColor = Color(0xFF0A1019),
                                focusedTextColor        = TextOnDark,
                                unfocusedTextColor      = TextOnDark,
                                cursorColor             = EmeraldGreen
                            ),
                            textStyle       = LocalTextStyle.current.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp),
                            maxLines        = 5,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { sendTextMessage() })
                        )

                        Spacer(Modifier.width(8.dp))

                        // Bouncy animated send button
                        Box(
                            Modifier
                                .size(48.dp)
                                .scale(sendScale)
                                .clip(CircleShape)
                                .background(
                                    if (canSend) Brush.linearGradient(listOf(EmeraldDeep, EmeraldGreen))
                                    else Brush.linearGradient(listOf(DarkCard, DarkCardAlt))
                                )
                                .clickable(enabled = canSend) { sendTextMessage() },
                            Alignment.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send, null,
                                tint     = if (canSend) Color.White else TextOnDarkMuted,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        // Properly handle keyboard insets so LazyColumn scrolls when keyboard is open
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .navigationBarsPadding()
            .imePadding()
        
        when {
            isLoadingMsgs -> {
                Column(contentModifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MessageBubbleSkeleton(isMe = false)
                    MessageBubbleSkeleton(isMe = true)
                    MessageBubbleSkeleton(isMe = false, width = 0.55f)
                    MessageBubbleSkeleton(isMe = true, width = 0.35f)
                    MessageBubbleSkeleton(isMe = false, width = 0.7f)
                    MessageBubbleSkeleton(isMe = true, width = 0.45f)
                }
            }
            allMessages.isEmpty() -> {
                Box(contentModifier, Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(80.dp).clip(CircleShape)
                                .background(Brush.linearGradient(listOf(EmeraldDeep.copy(0.25f), EmeraldGreen.copy(0.25f))))
                                .border(1.dp, EmeraldGreen.copy(0.3f), CircleShape),
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(38.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("No messages yet", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = TextOnDark)
                        Spacer(Modifier.height(6.dp))
                        Text("Say hello to $friendName!", fontSize = 13.sp, color = TextOnDarkMuted)
                    }
                }
            }
            else -> {
                // FIX: reversed LazyColumn so newest messages are always visible at the bottom
                // without needing to scroll manually after every poll
                // Keyboard insets are handled at the top-level contentModifier
                LazyColumn(
                    state           = listState,
                    modifier        = contentModifier,
                    contentPadding  = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    reverseLayout   = true,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(reversedMessages, key = { it.id }) { msg ->
                        DarkMessageBubble(
                            msg                = msg,
                            isMe               = msg.senderId == myTrackId,
                            myTrackId          = myTrackId,
                            friendId           = friendId,
                            friendAvatarBase64 = friendAvatarBase64,
                            friendName         = friendName,
                            onLongPress        = { selectedMsg = msg; showMsgMenu = true },
                            onImageTap         = { base64 -> viewingImage = base64 }
                        )
                    }
                }
            }
        }
    }
}

// ─── Full-screen image viewer ─────────────────────────────────────────────────

@Composable
fun FullScreenImageViewer(base64: String, onDismiss: () -> Unit) {
    val bitmap = remember(base64) { base64ToBitmap(base64) }
    Dialog(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxWidth().wrapContentHeight().clip(RoundedCornerShape(16.dp)).background(Color.Black), Alignment.Center) {
            if (bitmap != null) {
                androidx.compose.foundation.Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Full image",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)
                )
            }
            Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(36.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.6f)).clickable { onDismiss() }, Alignment.Center) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

// ─── WhatsApp-style menu items ────────────────────────────────────────────────

@Composable
private fun WaMenuItem(label: String, textColor: Color = TextOnDark, onClick: () -> Unit) {
    Column {
        Box(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(label, fontSize = 15.sp, color = textColor, fontWeight = FontWeight.Normal)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(DarkBorderLight))
    }
}

@Composable
private fun WaMenuItemLast(label: String, textColor: Color = TextOnDark, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(label, fontSize = 15.sp, color = textColor, fontWeight = FontWeight.Normal)
    }
}

// ─── Clear chat dialog ────────────────────────────────────────────────────────

@Composable
private fun DarkClearChatDialog(friendId: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = DarkCard, modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorderLight)) {
            Column(Modifier.padding(24.dp)) {
                Text("Clear chat?", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = TextOnDark)
                Spacer(Modifier.height(8.dp))
                Text("All messages with $friendId will be permanently deleted.", fontSize = 14.sp, color = TextOnDarkMuted, lineHeight = 21.sp)
                Spacer(Modifier.height(24.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(14.dp)).background(DarkCardAlt).clickable { onDismiss() }, Alignment.Center) {
                        Text("Cancel", color = TextOnDarkMuted, fontWeight = FontWeight.SemiBold)
                    }
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(14.dp)).background(RedRecord.copy(alpha = 0.15f)).clickable { onConfirm() }, Alignment.Center) {
                        Text("Delete", fontWeight = FontWeight.ExtraBold, color = RedRecord)
                    }
                }
            }
        }
    }
}

// ─── Message tick indicator ───────────────────────────────────────────────────

@Composable
private fun MessageTicks(msg: ChatMessage, friendId: String, onGreenBubble: Boolean = false) {
    val muted = if (onGreenBubble) Color.White.copy(alpha = 0.55f) else TextOnDarkMuted
    val read  = if (onGreenBubble) Color.White else EmeraldGreen
    when {
        msg.isPending              -> Icon(Icons.Default.AccessTime, contentDescription = null, tint = muted, modifier = Modifier.size(10.dp))
        msg.readBy.contains(friendId) -> Icon(Icons.Default.DoneAll, contentDescription = null, tint = read,  modifier = Modifier.size(12.dp))
        else                       -> Icon(Icons.Default.Check,      contentDescription = null, tint = muted, modifier = Modifier.size(12.dp))
    }
}

// ─── Image message bubble content ────────────────────────────────────────────

@Composable
private fun ImageBubbleContent(
    base64: String,
    isMe: Boolean,
    isPending: Boolean
) {
    val bitmap = remember(base64) { base64ToBitmap(base64) }
    Box(
        Modifier
            .widthIn(min = 120.dp, max = 240.dp)
            .heightIn(min = 80.dp, max = 240.dp)
            .clip(RoundedCornerShape(
                topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (isMe) 18.dp else 4.dp,
                bottomEnd   = if (isMe) 4.dp  else 18.dp
            ))
    ) {
        if (bitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isPending) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 2.dp)
                }
            }
        } else {
            Box(Modifier.size(160.dp, 120.dp).background(DarkCardAlt), Alignment.Center) {
                if (base64.isBlank()) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = EmeraldGreen, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Image, contentDescription = null, tint = TextOnDarkMuted, modifier = Modifier.size(40.dp))
                }
            }
        }
    }
}

// ─── Forward message screen (WhatsApp-style) ─────────────────────────────────

@Composable
private fun ForwardDialog(
    msg: ChatMessage,
    myTrackId: String,
    myName: String,
    contacts: List<SavedFriend>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query        by remember { mutableStateOf("") }
    val selected     = remember { mutableStateListOf<String>() }
    var isForwarding by remember { mutableStateOf(false) }
    var doneCount    by remember { mutableStateOf(0) }

    val filtered = remember(query, contacts) {
        if (query.isBlank()) contacts
        else contacts.filter { it.displayName.contains(query, ignoreCase = true) || it.trackId.contains(query, ignoreCase = true) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(DarkBg)) {
            Column(Modifier.fillMaxSize()) {

                // ── Header
                Box(Modifier.fillMaxWidth().background(DarkSurface).padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close", tint = TextOnDark)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Forward message", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = TextOnDark)
                            if (selected.isNotEmpty())
                                Text("${selected.size} selected", fontSize = 12.sp, color = EmeraldGreen)
                        }
                    }
                }

                // ── Search bar
                Box(Modifier.fillMaxWidth().background(DarkSurface).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(DarkCardAlt).padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = TextOnDarkMuted, modifier = Modifier.size(18.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            textStyle = androidx.compose.ui.text.TextStyle(color = TextOnDark, fontSize = 15.sp),
                            singleLine = true,
                            cursorBrush = SolidColor(EmeraldGreen),
                            decorationBox = { inner ->
                                if (query.isEmpty()) Text("Search contacts…", fontSize = 15.sp, color = TextOnDarkMuted)
                                inner()
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (query.isNotEmpty())
                            Icon(Icons.Default.Close, contentDescription = null, tint = TextOnDarkMuted,
                                modifier = Modifier.size(16.dp).clickable { query = "" })
                    }
                }

                Spacer(Modifier.height(1.dp))

                // ── Contact list
                if (filtered.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                        Text(
                            if (contacts.isEmpty()) "No contacts available" else "No contacts matching ‘$query’",
                            fontSize = 14.sp, color = TextOnDarkMuted
                        )
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        item { Spacer(Modifier.height(8.dp)) }
                        items(filtered) { c ->
                            val isSelected = c.trackId in selected
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        if (isSelected) selected.remove(c.trackId)
                                        else selected.add(c.trackId)
                                    }
                                    .background(if (isSelected) EmeraldGreen.copy(alpha = 0.08f) else Color.Transparent)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // Avatar
                                Box(Modifier.size(46.dp).clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(EmeraldDeep, EmeraldGreen))),
                                    Alignment.Center) {
                                    val bmp = remember(c.avatarBase64) { base64ToBitmap(c.avatarBase64) }
                                    if (bmp != null) {
                                        androidx.compose.foundation.Image(
                                            bitmap = bmp.asImageBitmap(), contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize().clip(CircleShape)
                                        )
                                    } else {
                                        Text(
                                            c.displayName.firstOrNull()?.toString()?.uppercase() ?: "?",
                                            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DarkBg
                                        )
                                    }
                                }
                                // Name
                                Column(Modifier.weight(1f)) {
                                    Text(c.displayName.ifBlank { c.trackId }, fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold, color = TextOnDark)
                                    Text(c.trackId, fontSize = 11.sp, color = TextOnDarkMuted,
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                                }
                                // Checkbox
                                Box(
                                    Modifier.size(24.dp).clip(CircleShape)
                                        .background(if (isSelected) EmeraldGreen else DarkCardAlt)
                                        .border(1.5.dp, if (isSelected) EmeraldGreen else DarkBorderLight, CircleShape),
                                    Alignment.Center
                                ) {
                                    if (isSelected)
                                        Icon(Icons.Default.Check, contentDescription = null,
                                            tint = DarkBg, modifier = Modifier.size(14.dp))
                                }
                            }
                            Box(Modifier.fillMaxWidth().padding(start = 76.dp).height(0.5.dp).background(DarkBorderLight))
                        }
                        item { Spacer(Modifier.height(80.dp)) }
                    }
                }
            }

            // ── Forward FAB
            if (selected.isNotEmpty()) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 24.dp)
                        .size(60.dp).clip(CircleShape)
                        .background(
                            if (isForwarding) Brush.radialGradient(listOf(EmeraldDeep, EmeraldDeep))
                            else Brush.radialGradient(listOf(EmeraldGreen, EmeraldDeep))
                        )
                        .clickable(enabled = !isForwarding) {
                            isForwarding = true
                            scope.launch {
                                selected.toList().forEach { targetId ->
                                    val contact = contacts.find { it.trackId == targetId } ?: return@forEach
                                    val convId  = makeConvId(myTrackId, contact.trackId)
                                    withContext(Dispatchers.IO) {
                                        chatHttpPost("/api/chat/send", JSONObject().apply {
                                            put("conversationId", convId)
                                            put("senderId",       myTrackId)
                                            put("senderName",     myName)
                                            put("receiverId",     contact.trackId)
                                            put("receiverName",   contact.displayName)
                                            val rawText = if (msg.type != "text") "__${msg.type}__" else msg.text
                                            put("text",        EncryptionUtil.encrypt(rawText))
                                            put("type",        msg.type)
                                            put("imageBase64", EncryptionUtil.encrypt(msg.imageBase64))
                                        })
                                    }
                                    doneCount++
                                }
                                delay(600L)
                                onDismiss()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isForwarding)
                        CircularProgressIndicator(Modifier.size(26.dp), color = DarkBg, strokeWidth = 2.5.dp)
                    else
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Forward", tint = DarkBg, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

// ─── Message bubble skeleton ──────────────────────────────────────────────────

@Composable
private fun MessageBubbleSkeleton(isMe: Boolean, width: Float = 0.65f) {
    val infiniteTransition = rememberInfiniteTransition(label = "bubble_shimmer")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.25f, targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ), label = "alpha"
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier
                .fillMaxWidth(width)
                .height(40.dp)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (isMe) 18.dp else 4.dp, bottomEnd = if (isMe) 4.dp else 18.dp))
                .background(DarkCard.copy(alpha = alpha))
        )
    }
}

// ─── Message bubble ───────────────────────────────────────────────────────────

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DarkMessageBubble(
    msg: ChatMessage,
    isMe: Boolean,
    myTrackId: String = "",
    friendId: String  = "",
    friendAvatarBase64: String = "",
    friendName: String = "",
    onLongPress: (() -> Unit)? = null,
    onImageTap: ((String) -> Unit)? = null,
    onVideoPlay: ((String) -> Unit)? = null
) {
    val ctx     = LocalContext.current
    val timeStr = remember(msg.timestamp) { formatTimestamp(msg.timestamp) }
    val isImageMsg = msg.type == "image" && msg.imageBase64.isNotBlank()

    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start
    ) {
        // Friend avatar next to received messages (React chat-window.tsx style)
        if (!isMe) {
            val avatarBmp = remember(friendAvatarBase64) {
                if (friendAvatarBase64.isNotBlank()) base64ToBitmap(friendAvatarBase64) else null
            }
            Box(
                Modifier.size(28.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(EmeraldDeep, EmeraldGreen))),
                Alignment.Center
            ) {
                if (avatarBmp != null) {
                    androidx.compose.foundation.Image(
                        bitmap = avatarBmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                    )
                } else {
                    Text(
                        (friendName.firstOrNull()?.toString()?.uppercase() ?: "?"),
                        fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = Color.White
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
        }

        Column(
            horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            if (isImageMsg) {
                Box(
                    Modifier.combinedClickable(
                        onClick   = { onImageTap?.invoke(msg.imageBase64) },
                        onLongClick = { onLongPress?.invoke() }
                    )
                ) {
                    ImageBubbleContent(
                        base64    = msg.imageBase64,
                        isMe      = isMe,
                        isPending = msg.isPending
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(timeStr, fontSize = 10.sp, color = TextOnDarkMuted)
                    if (isMe && friendId.isNotBlank()) MessageTicks(msg = msg, friendId = friendId, onGreenBubble = false)
                }
            } else {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(
                            topStart = 18.dp, topEnd = 18.dp,
                            bottomStart = if (isMe) 18.dp else 4.dp,
                            bottomEnd   = if (isMe) 4.dp  else 18.dp
                        ))
                        .background(
                            if (isMe) Brush.linearGradient(listOf(EmeraldDeep, EmeraldGreen))
                            else Brush.linearGradient(listOf(DarkCard, DarkCard))
                        )
                        .then(if (onLongPress != null) Modifier.combinedClickable(onClick = {}, onLongClick = { onLongPress() }) else Modifier)
                ) {
                    Column(Modifier.padding(horizontal = 13.dp, vertical = 8.dp)) {
                        Text(
                            msg.text,
                            fontSize = 15.sp,
                            color = if (isMe) Color.White else TextOnDark,
                            lineHeight = 22.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.align(Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(timeStr, fontSize = 10.sp, color = if (isMe) Color.White.copy(0.7f) else TextOnDarkMuted)
                            if (isMe && friendId.isNotBlank()) MessageTicks(msg = msg, friendId = friendId, onGreenBubble = true)
                        }
                    }
                }
            }
        }

        if (isMe) Spacer(Modifier.width(6.dp))
    }
}

// ─── Legacy alias ─────────────────────────────────────────────────────────────

@Composable
fun MessageBubble(msg: ChatMessage, isMe: Boolean) = DarkMessageBubble(msg, isMe)
