package com.lantern.tv.ui

import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.lantern.tv.discovery.DiscoveredServer
import com.lantern.tv.network.MediaItem
import com.lantern.tv.network.PlaybackPlan
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private val Background = Color(0xFF080A09)
private val Surface = Color(0xFF171A18)
private val SurfaceRaised = Color(0xFF222623)
private val Foreground = Color(0xFFF5F5F3)
private val Muted = Color(0xFFB4BCB7)
private val Accent = Color(0xFF8CE3BA)
private val Warning = Color(0xFFFFC36B)
private val Outline = Color(0xFF4A514C)

private data class TvNavItem(val route: String, val label: String)

private val TvNavigation = listOf(
    TvNavItem("library", "首页"),
    TvNavItem("movies", "电影"),
    TvNavItem("series", "剧集"),
    TvNavItem("favorites", "收藏"),
    TvNavItem("history", "历史"),
    TvNavItem("settings", "设置"),
)

@Composable
private fun ScreenBackground(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF111512), Background, Color(0xFF050706)))),
    ) { content() }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(Foreground),
            contentAlignment = Alignment.Center,
        ) {
            Text("L", color = Background, fontWeight = FontWeight.Black, fontSize = 19.sp)
        }
        Column {
            Text("LANtern", color = Foreground, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("家庭媒体", color = Muted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun TvTopBar(
    currentPage: String,
    connected: Boolean,
    serverUrl: String,
    onNavigate: (String) -> Unit,
) {
    var time by remember { mutableStateOf(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    LaunchedEffect(Unit) {
        while (true) {
            time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            delay(30_000)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 52.dp, vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(210.dp)) { Brand() }
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(999.dp)).background(Color.White.copy(alpha = .08f)).padding(6.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            TvNavigation.forEach { item ->
                TopNavItem(
                    label = item.label,
                    selected = item.route == currentPage,
                    onClick = { onNavigate(item.route) },
                )
            }
        }
        Row(
            Modifier.width(250.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (connected) Accent else Warning))
            Text(
                if (connected) serverUrl.removePrefix("http://").removeSuffix("/") else "未连接",
                color = Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 9.dp).width(155.dp),
            )
            Text(time, color = Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TopNavItem(label: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "nav-focus-scale")
    Box(
        Modifier
            .padding(horizontal = 2.dp)
            .scale(scale)
            .shadow(if (focused) 14.dp else 0.dp, RoundedCornerShape(999.dp))
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    selected -> Foreground
                    focused -> Color.White.copy(alpha = .18f)
                    else -> Color.Transparent
                },
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .focusable()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            label,
            color = if (selected) Background else Foreground,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun MessageBanner(message: String?) {
    if (message == null) return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF3C2D18)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Warning))
        Text(message, color = Color(0xFFFFE4B5), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "focus-scale")
    val requesterModifier = focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
    Box(
        modifier
            .scale(scale)
            .shadow(if (focused) 18.dp else 0.dp, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color(0xFF303532) else Surface)
            .then(requesterModifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .focusable(enabled),
    ) { content() }
}

@Composable
private fun AddressField(value: String, onValueChange: (String) -> Unit, focusRequester: FocusRequester) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        textStyle = TextStyle(color = Foreground, fontSize = 20.sp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF111411))
            .border(1.dp, Outline, RoundedCornerShape(10.dp))
            .focusRequester(focusRequester)
            .padding(horizontal = 18.dp, vertical = 17.dp),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isBlank()) Text("例如 192.168.1.10", color = Color(0xFF747D77), fontSize = 20.sp)
                inner()
            }
        },
    )
}

@Composable
fun ServerDiscoveryScreen(
    servers: List<DiscoveredServer>,
    savedUrl: String,
    loading: Boolean,
    message: String?,
    diagnostics: List<String>,
    onConnect: (String) -> Unit,
    onBack: () -> Unit,
) = ScreenBackground {
    var address by remember(savedUrl) { mutableStateOf(savedUrl.removePrefix("http://").removeSuffix("/")) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val addressFocus = remember { FocusRequester() }
    val firstServerFocus = remember { FocusRequester() }
    LaunchedEffect(servers.size) {
        if (servers.isEmpty()) addressFocus.requestFocus() else firstServerFocus.requestFocus()
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 64.dp, vertical = 42.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Brand()
            Spacer(Modifier.weight(1f))
            Button(onClick = onBack) { Text("返回首页") }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("连接到你的媒体服务", color = Foreground, fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
                Text("LANtern 会自动查找同一局域网中的电脑。也可以手动输入 PC 的 IP 地址。", color = Muted, fontSize = 19.sp, lineHeight = 29.sp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (servers.isEmpty()) Warning else Accent))
                    Text(if (servers.isEmpty()) "正在搜索局域网服务" else "发现 ${servers.size} 个可用服务", color = if (servers.isEmpty()) Warning else Accent, fontSize = 16.sp)
                }
            }
            Column(Modifier.weight(1.12f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("发现的服务", color = Foreground, style = MaterialTheme.typography.titleMedium)
                servers.forEachIndexed { index, server ->
                    FocusSurface(
                        onClick = { onConnect(server.baseUrl) },
                        enabled = !loading,
                        focusRequester = if (index == 0) firstServerFocus else null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(38.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFF294438)), contentAlignment = Alignment.Center) {
                                Text("PC", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(server.name, color = Foreground, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                                Text("${server.host}:${server.port}", color = Muted, fontSize = 15.sp)
                            }
                            Text("连接", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (servers.isEmpty()) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface).border(1.dp, Outline, RoundedCornerShape(12.dp)).padding(24.dp)) {
                        Text("暂未发现服务，请确认 PC 端已启动且设备位于同一 Wi-Fi。", color = Muted, fontSize = 16.sp)
                    }
                }
                Text("手动连接", color = Foreground, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                AddressField(address, onValueChange = { address = it }, focusRequester = addressFocus)
                Button(
                    onClick = { onConnect(address) },
                    enabled = !loading && address.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                ) { Text(if (loading) "正在连接…" else "连接 PC", fontSize = 18.sp) }
            }
        }
        MessageBanner(message)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { showDiagnostics = !showDiagnostics }) { Text(if (showDiagnostics) "收起诊断" else "连接诊断") }
            Text("手机端可点击输入；TV 端请使用遥控器选择。", color = Color(0xFF7F8982), fontSize = 14.sp)
        }
        if (showDiagnostics) {
            Text(
                diagnostics.takeLast(10).joinToString("\n").ifBlank { "等待搜索或连接…" },
                color = Color(0xFF9FA9A3),
                fontSize = 14.sp,
                lineHeight = 22.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF101311)).padding(18.dp),
            )
        }
    }
}

@Composable
fun LibraryScreen(
    media: List<MediaItem>,
    loading: Boolean,
    message: String?,
    serverUrl: String,
    connected: Boolean,
    onPlay: (MediaItem) -> Unit,
    onRefresh: () -> Unit,
    onNavigate: (String) -> Unit,
    onAddConnection: () -> Unit,
) = ScreenBackground {
    val featured = media.firstOrNull()
    Column(Modifier.fillMaxSize()) {
        TvTopBar("library", connected, serverUrl, onNavigate)
        MessageBanner(message)
        if (!connected) {
            Column(
                Modifier.fillMaxSize().padding(52.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Button(onClick = onAddConnection, modifier = Modifier.heightIn(min = 72.dp)) {
                    Text("＋  添加连接", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                }
                Text("连接同一局域网中的 LANtern PC", color = Muted, fontSize = 16.sp, modifier = Modifier.padding(top = 16.dp))
            }
        } else if (media.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(52.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (loading) "正在读取媒体库…" else "媒体库还是空的", color = Foreground, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
                Text(if (loading) "请稍候" else "在 PC 端选择媒体目录并完成扫描后，再回到这里刷新。", color = Muted, fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp))
                Button(onClick = onRefresh, enabled = !loading) { Text(if (loading) "加载中…" else "刷新媒体库") }
            }
        } else {
            val hero = featured!!
            Row(Modifier.fillMaxWidth().padding(horizontal = 52.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                    Text("现在播放", color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(displayTitle(hero.fileName), color = Foreground, fontSize = 42.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(mediaMeta(hero), color = Muted, fontSize = 17.sp)
                    Text("播放计划会结合此文件的容器、音视频编码与当前设备能力自动选择。", color = Color(0xFFCED4D0), fontSize = 17.sp, lineHeight = 26.sp, modifier = Modifier.fillMaxWidth(.84f))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Button(onClick = { onPlay(hero) }, enabled = !loading, modifier = Modifier.heightIn(min = 54.dp)) { Text("播放", fontSize = 17.sp) }
                        Button(onClick = onRefresh, enabled = !loading, modifier = Modifier.heightIn(min = 54.dp)) { Text(if (loading) "刷新中…" else "刷新", fontSize = 17.sp) }
                    }
                }
                Box(
                    Modifier.weight(.72f).aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(mediaBrush(hero)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(hero.container.uppercase(), color = Color.White.copy(alpha = .88f), fontSize = 46.sp, fontWeight = FontWeight.Black)
                        Text(hero.videoCodec?.uppercase() ?: "VIDEO", color = Color.White.copy(alpha = .7f), fontSize = 16.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 52.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("全部媒体", color = Foreground, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Text("${media.size} 项", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(230.dp),
                contentPadding = PaddingValues(start = 52.dp, end = 52.dp, bottom = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(media, key = { it.id }) { item -> MediaCard(item = item, enabled = !loading, onClick = { onPlay(item) }) }
            }
        }
    }
}

@Composable
fun CatalogScreen(
    currentPage: String,
    title: String,
    media: List<MediaItem>,
    connected: Boolean,
    serverUrl: String,
    onNavigate: (String) -> Unit,
    onAddConnection: () -> Unit,
) = ScreenBackground {
    Column(Modifier.fillMaxSize()) {
        TvTopBar(currentPage, connected, serverUrl, onNavigate)
        Row(
            Modifier.fillMaxWidth().padding(start = 52.dp, end = 52.dp, top = 26.dp, bottom = 18.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(title, color = Foreground, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
            Text(if (connected) "${media.size} 项" else "未连接", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp, bottom = 4.dp))
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 52.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!connected) {
                Text("连接服务器后浏览$title", color = Foreground, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Button(onClick = onAddConnection, modifier = Modifier.padding(top = 22.dp).heightIn(min = 58.dp)) {
                    Text("添加连接", fontSize = 18.sp)
                }
            } else {
                Text("${title}分类即将可用", color = Foreground, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "当前服务协议尚未提供媒体类型、收藏和观看历史字段。现有媒体仍可从首页播放。",
                    color = Muted,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun MediaCard(item: MediaItem, enabled: Boolean, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(mediaBrush(item)), contentAlignment = Alignment.Center) {
                Text(item.container.uppercase(), color = Color.White.copy(alpha = .86f), fontSize = 28.sp, fontWeight = FontWeight.Black)
            }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(displayTitle(item.fileName), color = Foreground, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(mediaMeta(item), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
@OptIn(markerClass = [UnstableApi::class])
fun PlayerScreen(player: Player?, media: MediaItem?, plan: PlaybackPlan?, message: String?) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                object : PlayerView(context) {
                    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                        if (event.action == KeyEvent.ACTION_DOWN) {
                            when (event.keyCode) {
                                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                                    player?.seekBack()
                                    showController()
                                    return true
                                }
                                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                    player?.seekForward()
                                    showController()
                                    return true
                                }
                            }
                        }
                        return super.dispatchKeyEvent(event)
                    }
                }.apply {
                    useController = true
                    controllerAutoShow = true
                    controllerShowTimeoutMs = 5_000
                    setShowRewindButton(true)
                    setShowFastForwardButton(true)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    requestFocus()
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .72f), Color.Transparent))).padding(28.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(media?.let { displayTitle(it.fileName) } ?: "正在准备播放", color = Foreground, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                if (plan != null) Text("${plan.mode.uppercase()} · ${plan.reason}", color = Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text("返回键停止播放", color = Muted, fontSize = 14.sp)
        }
        if (message != null) {
            Box(Modifier.align(Alignment.BottomCenter).padding(28.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xDD3C2D18)).padding(horizontal = 18.dp, vertical = 13.dp)) {
                Text(message, color = Color(0xFFFFE4B5), fontSize = 16.sp)
            }
        }
    }
}

@Composable
fun SettingsScreen(
    serverUrl: String,
    authorized: Boolean,
    capabilitySummary: String?,
    onNavigate: (String) -> Unit,
    onChangeServer: () -> Unit,
) = ScreenBackground {
    Column(Modifier.fillMaxSize()) {
        TvTopBar("settings", authorized && serverUrl.isNotBlank(), serverUrl, onNavigate)
        Text("设置", color = Foreground, fontSize = 36.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 56.dp, top = 28.dp, bottom = 24.dp))
        Row(Modifier.fillMaxSize().padding(start = 56.dp, end = 56.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Column(Modifier.width(230.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SurfaceRaised).border(2.dp, Foreground, RoundedCornerShape(12.dp))) {
                    Text("当前服务器", color = Foreground, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(18.dp))
                }
                FocusSurface(onClick = onChangeServer, modifier = Modifier.fillMaxWidth()) { Text("切换服务器", color = Muted, fontSize = 18.sp, modifier = Modifier.padding(18.dp)) }
            }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Surface).padding(28.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Text("连接与播放能力", color = Foreground, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                SettingRow("服务器地址", serverUrl.ifBlank { "未选择" })
                SettingRow("授权状态", if (authorized) "已授权" else "未授权", if (authorized) Accent else Warning)
                SettingRow("终端能力", capabilitySummary ?: "连接服务器后自动分析并同步")
                Box(Modifier.fillMaxWidth().height(1.dp).background(Outline))
                Text("LANtern 会在连接时分析本机解码器，并把能力快照同步给 PC。播放失败时会自动尝试更安全的计划。", color = Muted, fontSize = 16.sp, lineHeight = 25.sp)
                Button(onClick = onChangeServer, modifier = Modifier.heightIn(min = 54.dp)) { Text("选择其他服务器", fontSize = 17.sp) }
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, value: String, valueColor: Color = Foreground) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, color = Muted, fontSize = 16.sp, modifier = Modifier.width(150.dp))
        Text(value, color = valueColor, fontSize = 17.sp, modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

private fun displayTitle(fileName: String): String = fileName.substringBeforeLast('.', fileName)

private fun mediaMeta(item: MediaItem): String {
    val resolution = if (item.width != null && item.height != null) "${item.width}×${item.height}" else "未知分辨率"
    return "${item.container.uppercase()} · ${item.videoCodec?.uppercase() ?: "未知视频"} · ${item.audioCodec?.uppercase() ?: "未知音频"} · $resolution"
}

private fun mediaBrush(item: MediaItem): Brush {
    val colors = when (item.videoCodec?.lowercase()) {
        "hevc", "h265" -> listOf(Color(0xFF16423A), Color(0xFF0C2624))
        "h264", "avc" -> listOf(Color(0xFF32475A), Color(0xFF172633))
        "vp9", "av1" -> listOf(Color(0xFF5A4325), Color(0xFF2D2519))
        else -> listOf(Color(0xFF3E4140), Color(0xFF1D211F))
    }
    return Brush.linearGradient(colors)
}
