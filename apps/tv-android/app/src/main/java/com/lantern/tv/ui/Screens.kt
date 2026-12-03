package com.lantern.tv.ui

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.lantern.tv.R
import com.lantern.tv.discovery.DiscoveredServer
import com.lantern.tv.network.MediaItem
import com.lantern.tv.network.PlaybackPlan
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private val Abyss = Color(0xFF061014)
private val Foreground = Color(0xFFF5F5F7)
private val Muted = Color(0xB8F5F5F7)
private val Faint = Color(0x7AF5F5F7)
private val Online = Color(0xFF69D09B)
private val Warning = Color(0xFFFFC36B)
private val Glass = Color(0x292A2A2A)
private val GlassStrong = Color(0x543A3A3A)
private val GlassFocused = Color(0x704D4D4D)
private val Divider = Color(0x1FFFFFFF)
private val CardShape = RoundedCornerShape(12.dp)
private val PanelShape = RoundedCornerShape(22.dp)

private data class TvNavItem(val route: String, val label: String)

private data class SettingCategory(val key: String, val title: String, val detail: String)

private val TvNavigation = listOf(
    TvNavItem("library", "首页"),
    TvNavItem("movies", "电影"),
    TvNavItem("series", "剧集"),
    TvNavItem("favorites", "收藏"),
    TvNavItem("history", "历史"),
    TvNavItem("settings", "设置"),
)

private val SettingCategories = listOf(
    SettingCategory("playback", "播放", "质量与连续播放"),
    SettingCategory("subtitles", "字幕", "语言与样式"),
    SettingCategory("display", "显示", "界面与动效"),
    SettingCategory("server", "服务器", "连接与设备"),
)

private val Artwork = intArrayOf(
    R.drawable.abyss_card_1,
    R.drawable.abyss_card_2,
    R.drawable.abyss_card_3,
    R.drawable.abyss_card_4,
)

@Composable
private fun AbyssBackground(hero: Boolean = false, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Abyss)) {
        if (hero) {
            Image(
                painter = painterResource(R.drawable.tv_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0f to Color(0xF003080A),
                        .38f to Color(0xA003080A),
                        .7f to Color(0x1603080A),
                        1f to Color(0x5C03080A),
                    ),
                ),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color(0x5C030709),
                        .2f to Color.Transparent,
                        .58f to Color.Transparent,
                        1f to Abyss,
                    ),
                ),
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        colors = listOf(Color(0x4D526F7E), Color.Transparent),
                        center = Offset(1450f, 0f),
                        radius = 980f,
                    ),
                ),
            )
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0xFF091216), Abyss))))
        }
        content()
    }
}

@Composable
private fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = PanelShape,
    strong: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .shadow(28.dp, shape)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (strong) .22f else .14f),
                        if (strong) GlassStrong else Glass,
                        Color.White.copy(alpha = if (strong) .09f else .05f),
                    ),
                ),
            ),
    ) {
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = .09f), Color.Transparent), endY = 180f),
            ),
        )
        content()
    }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Image(
            painter = painterResource(R.drawable.lantern_mark),
            contentDescription = null,
            modifier = Modifier.size(34.dp),
        )
        Text("LANtern", color = Foreground, fontSize = 19.sp, fontWeight = FontWeight.Bold)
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
    val selectedFocusRequester = remember(currentPage) { FocusRequester() }
    LaunchedEffect(Unit) {
        while (true) {
            time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            delay(30_000)
        }
    }
    LaunchedEffect(currentPage) { selectedFocusRequester.requestFocus() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(160.dp)) { Brand() }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            GlassPanel(shape = RoundedCornerShape(28.dp), strong = true) {
                Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TvNavigation.forEach { item ->
                        TopNavItem(
                            label = item.label,
                            selected = item.route == currentPage,
                            focusRequester = if (item.route == currentPage) selectedFocusRequester else null,
                            onClick = { onNavigate(item.route) },
                        )
                    }
                }
            }
        }
        Row(
            Modifier.width(210.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(if (connected) Online else Color(0xFFA0A5AD)),
            )
            Text(
                if (connected) serverUrl.removePrefix("http://").removeSuffix("/") else "未连接",
                color = if (connected) Muted else Faint,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 9.dp).widthIn(max = 118.dp),
            )
            Box(Modifier.padding(horizontal = 12.dp).width(1.dp).height(20.dp).background(Divider))
            Text(time, color = Foreground.copy(alpha = .88f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TopNavItem(label: String, selected: Boolean, focusRequester: FocusRequester?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "nav-focus-scale")
    Box(
        Modifier
            .scale(scale)
            .shadow(if (focused || selected) 12.dp else 0.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(
                when {
                    selected -> Brush.verticalGradient(listOf(Color.White, Color(0xFFE8EBEE)))
                    focused -> Brush.linearGradient(listOf(Color.White.copy(alpha = .22f), Color.White.copy(alpha = .12f)))
                    else -> Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                },
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .focusable()
            .padding(horizontal = 13.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = if (selected) Color(0xFF101214) else Foreground.copy(alpha = if (focused) .96f else .72f),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
        )
    }
}

@Composable
private fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    shape: RoundedCornerShape = CardShape,
    focusScale: Float = 1.045f,
    background: Color = Glass,
    focusedBackground: Color = GlassFocused,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) focusScale else 1f, label = "focus-scale")
    val requesterModifier = focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
    Box(
        modifier
            .scale(scale)
            .shadow(if (focused) 26.dp else 0.dp, shape)
            .clip(shape)
            .background(if (focused) focusedBackground else background)
            .then(requesterModifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .focusable(enabled),
    ) { content() }
}

@Composable
private fun MessageBanner(message: String?, modifier: Modifier = Modifier) {
    if (message == null) return
    GlassPanel(modifier = modifier, shape = RoundedCornerShape(12.dp), strong = true) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Warning))
            Text(message, color = Foreground, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PrimaryButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, label = "primary-scale")
    Row(
        modifier
            .scale(scale)
            .shadow(if (focused) 24.dp else 12.dp, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE8EBEE))))
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .focusable(enabled)
            .padding(horizontal = 26.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlayGlyph(Color(0xFF101214))
        Text(label, color = Color(0xFF101214), fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PlayGlyph(color: Color) {
    Canvas(Modifier.size(17.dp)) {
        val path = Path().apply {
            moveTo(size.width * .24f, size.height * .12f)
            lineTo(size.width * .86f, size.height * .5f)
            lineTo(size.width * .24f, size.height * .88f)
            close()
        }
        drawPath(path, color)
    }
}

@Composable
private fun PlusGlyph(color: Color) {
    Canvas(Modifier.size(27.dp)) {
        drawLine(color, Offset(size.width / 2, 3f), Offset(size.width / 2, size.height - 3f), 3.5f, StrokeCap.Round)
        drawLine(color, Offset(3f, size.height / 2), Offset(size.width - 3f, size.height / 2), 3.5f, StrokeCap.Round)
    }
}

@Composable
private fun AddConnectionCard(compact: Boolean = false, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.width(if (compact) 230.dp else 270.dp).height(if (compact) 132.dp else 160.dp),
        shape = RoundedCornerShape(28.dp),
        focusScale = 1.06f,
        background = GlassStrong,
        focusedBackground = Color(0x6BFFFFFF),
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = .16f), Color.Transparent),
                    center = Offset(80f, 0f),
                    radius = 360f,
                ),
            ),
        ) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .shadow(18.dp, RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE4E8EB)))),
                    contentAlignment = Alignment.Center,
                ) { PlusGlyph(Color(0xFF11171B)) }
                Text("添加连接", color = Foreground, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                Text("连接运行 LANtern 的电脑", color = Faint, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun AddressField(value: String, onValueChange: (String) -> Unit, focusRequester: FocusRequester) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        textStyle = TextStyle(color = Foreground, fontSize = 18.sp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color(0x29FFFFFF) else Color(0x42000000))
            .border(1.dp, if (focused) Color.White.copy(alpha = .22f) else Divider, RoundedCornerShape(12.dp))
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .padding(horizontal = 17.dp, vertical = 17.dp),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isBlank()) Text("例如 192.168.1.10", color = Faint, fontSize = 18.sp)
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
) = AbyssBackground {
    var address by remember(savedUrl) { mutableStateOf(savedUrl.removePrefix("http://").removeSuffix("/")) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val addressFocus = remember { FocusRequester() }
    val firstServerFocus = remember { FocusRequester() }
    LaunchedEffect(servers.size) {
        if (servers.isEmpty()) addressFocus.requestFocus() else firstServerFocus.requestFocus()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 56.dp, vertical = 38.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Brand()
            Spacer(Modifier.weight(1f))
            FocusSurface(onClick = onBack, background = Glass, focusedBackground = GlassFocused) {
                Text("返回首页", color = Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 13.dp))
            }
        }
        Row(Modifier.padding(top = 54.dp), verticalAlignment = Alignment.Bottom) {
            Text("添加连接", color = Foreground, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Text("选择服务器或输入地址", color = Faint, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp, bottom = 6.dp))
        }
        Box(Modifier.fillMaxWidth().padding(top = 18.dp).height(1.dp).background(Divider))
        Row(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            GlassPanel(Modifier.weight(1.18f).heightIn(min = 280.dp)) {
                Column {
                    PanelHeading("附近的服务器", "同一局域网内自动发现")
                    Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        servers.forEachIndexed { index, server ->
                            FocusSurface(
                                onClick = { onConnect(server.baseUrl) },
                                enabled = !loading,
                                focusRequester = if (index == 0) firstServerFocus else null,
                                modifier = Modifier.fillMaxWidth(),
                                background = Color.Transparent,
                                focusedBackground = Color.White.copy(alpha = .1f),
                            ) {
                                Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                                    DeviceTile()
                                    Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
                                        Text(server.name, color = Foreground, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                        Text("${server.host}:${server.port}", color = Faint, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                                    }
                                    Text("连接", color = Foreground.copy(alpha = .68f), fontSize = 14.sp)
                                }
                            }
                        }
                        if (servers.isEmpty()) {
                            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("正在搜索局域网服务", color = Foreground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text("请确认 PC 端已启动且设备位于同一网络", color = Faint, fontSize = 13.sp, modifier = Modifier.padding(top = 7.dp))
                            }
                        }
                    }
                }
            }
            GlassPanel(Modifier.weight(.96f).heightIn(min = 280.dp)) {
                Column {
                    PanelHeading("手动连接", "输入 LANtern 服务地址")
                    Column(Modifier.padding(22.dp)) {
                        Text("服务器地址", color = Faint, fontSize = 13.sp)
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { AddressField(address, { address = it }, addressFocus) }
                            PrimaryButton(if (loading) "连接中" else "连接", { onConnect(address) }, enabled = !loading && address.isNotBlank())
                        }
                    }
                }
            }
        }
        MessageBanner(message, Modifier.padding(top = 20.dp))
        Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FocusSurface(onClick = { showDiagnostics = !showDiagnostics }, background = Glass, focusedBackground = GlassFocused) {
                Text(if (showDiagnostics) "收起诊断" else "连接诊断", color = Foreground, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 17.dp, vertical = 12.dp))
            }
            Text("TV 端可使用遥控器选择服务器", color = Faint, fontSize = 13.sp)
        }
        if (showDiagnostics) {
            Text(
                diagnostics.takeLast(10).joinToString("\n").ifBlank { "等待搜索或连接…" },
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 21.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x52000000)).padding(18.dp),
            )
        }
    }
}

@Composable
private fun PanelHeading(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 20.dp), verticalArrangement = Arrangement.Center) {
        Text(title, color = Foreground, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(detail, color = Faint, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Divider))
}

@Composable
private fun DeviceTile() {
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(Foreground),
        contentAlignment = Alignment.Center,
    ) { Text("TV", color = Color(0xFF182129), fontSize = 13.sp, fontWeight = FontWeight.Black) }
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
) = AbyssBackground(hero = connected && media.isNotEmpty()) {
    Box(Modifier.fillMaxSize()) {
        when {
            !connected -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AddConnectionCard(onClick = onAddConnection)
            }
            media.isEmpty() -> Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(if (loading) "正在读取媒体库" else "媒体库还是空的", color = Foreground, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(if (loading) "请稍候" else "在 PC 端选择媒体目录并完成扫描", color = Faint, fontSize = 16.sp, modifier = Modifier.padding(top = 10.dp))
                PrimaryButton(if (loading) "加载中" else "刷新媒体库", onRefresh, enabled = !loading, modifier = Modifier.padding(top = 24.dp))
            }
            else -> HomeContent(media, loading, onPlay, onRefresh, onNavigate)
        }
        TvTopBar("library", connected, serverUrl, onNavigate)
        MessageBanner(message, Modifier.align(Alignment.TopCenter).padding(top = 92.dp))
    }
}

@Composable
private fun HomeContent(
    media: List<MediaItem>,
    loading: Boolean,
    onPlay: (MediaItem) -> Unit,
    onRefresh: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    val hero = media.first()
    Column(Modifier.fillMaxSize().padding(top = 70.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.align(Alignment.CenterStart).padding(start = 42.dp, bottom = 14.dp).widthIn(max = 420.dp),
            ) {
                Text(
                    displayTitle(hero.fileName),
                    color = Foreground,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    MetaChip(hero.container.uppercase())
                    hero.videoCodec?.let { MetaChip(it.uppercase()) }
                    if (hero.width != null && hero.height != null) MetaChip("${hero.width} × ${hero.height}")
                }
                Text(
                    "LANtern 会根据电视解码能力和网络状态，自动选择直接播放、封装转换或转码。",
                    color = Foreground.copy(alpha = .72f),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 16.dp).widthIn(max = 500.dp),
                )
                Box(Modifier.padding(top = 14.dp).width(240.dp).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = .2f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(.68f).background(Color.White.copy(alpha = .9f)))
                }
                Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    PrimaryButton("播放", { onPlay(hero) }, enabled = !loading)
                    FocusSurface(onClick = onRefresh, enabled = !loading, modifier = Modifier.size(52.dp), shape = CircleShape, background = GlassStrong, focusedBackground = GlassFocused) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("i", color = Foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        MediaStrip("媒体库", media, loading, onPlay, onNavigate)
    }
}

@Composable
private fun MetaChip(label: String) {
    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xB82A2A2A)).padding(horizontal = 11.dp, vertical = 6.dp)) {
        Text(label, color = Foreground.copy(alpha = .88f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MediaStrip(
    title: String,
    media: List<MediaItem>,
    loading: Boolean,
    onPlay: (MediaItem) -> Unit,
    onNavigate: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().height(182.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Abyss.copy(alpha = .92f))))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = Foreground, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            FocusSurface(onClick = { onNavigate("movies") }, background = Color.Transparent, focusedBackground = Color.White.copy(alpha = .1f)) {
                Text("全部", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
        LazyRow(
            contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 8.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(media, key = { _, item -> item.id }) { index, item ->
                LandscapeMediaCard(item, index, !loading) { onPlay(item) }
            }
        }
    }
}

@Composable
private fun LandscapeMediaCard(item: MediaItem, index: Int, enabled: Boolean, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.width(168.dp),
        focusScale = 1.08f,
        background = Color.Transparent,
        focusedBackground = Color.Transparent,
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(CardShape)) {
                Image(
                    painter = painterResource(artworkFor(index)),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99020507)))))
                Box(
                    Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB8000000)).padding(horizontal = 7.dp, vertical = 4.dp),
                ) { Text(item.container.uppercase(), color = Foreground, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
            Text(displayTitle(item.fileName), color = Foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
            Text(shortMeta(item), color = Faint, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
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
) = AbyssBackground {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = 106.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 56.dp), verticalAlignment = Alignment.Bottom) {
                Text(title, color = Foreground, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                Text(if (connected) "${media.size} 项" else "未连接", color = Faint, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, bottom = 5.dp))
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 56.dp, vertical = 18.dp).height(1.dp).background(Divider))
            when {
                !connected -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AddConnectionCard(compact = true, onClick = onAddConnection) }
                media.isEmpty() -> EmptyCatalog(title)
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    contentPadding = PaddingValues(start = 56.dp, end = 56.dp, bottom = 50.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    itemsIndexed(media, key = { _, item -> item.id }) { index, item ->
                        PortraitMediaCard(item, index)
                    }
                }
            }
        }
        TvTopBar(currentPage, connected, serverUrl, onNavigate)
    }
}

@Composable
private fun EmptyCatalog(title: String) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("暂无${title}内容", color = Foreground, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("当前媒体协议尚未提供分类、收藏和历史字段", color = Faint, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun PortraitMediaCard(item: MediaItem, index: Int) {
    FocusSurface(
        onClick = {},
        modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
        focusScale = 1.09f,
        background = Color.Transparent,
        focusedBackground = Color.Transparent,
    ) {
        Box(Modifier.fillMaxSize().clip(CardShape)) {
            Image(
                painter = painterResource(artworkFor(index)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0030608)), startY = 180f)))
            Column(Modifier.align(Alignment.BottomStart).padding(13.dp)) {
                Text(displayTitle(item.fileName), color = Foreground, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(shortMeta(item), color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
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
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .76f), Color.Transparent))).padding(30.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(media?.let { displayTitle(it.fileName) } ?: "正在准备播放", color = Foreground, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                if (plan != null) Text("${plan.mode.uppercase()} · ${plan.reason}", color = Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
            }
            Text("返回键停止播放", color = Muted, fontSize = 14.sp)
        }
        MessageBanner(message, Modifier.align(Alignment.BottomCenter).padding(28.dp))
    }
}

@Composable
fun SettingsScreen(
    serverUrl: String,
    authorized: Boolean,
    capabilitySummary: String?,
    onNavigate: (String) -> Unit,
    onChangeServer: () -> Unit,
) = AbyssBackground {
    val connected = authorized && serverUrl.isNotBlank()
    var category by remember { mutableStateOf("playback") }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = 78.dp, start = 56.dp, end = 56.dp, bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("设置", color = Foreground, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("客厅电视", color = Faint, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, bottom = 5.dp))
            }
            Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp).height(1.dp).background(Divider))
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                GlassPanel(Modifier.width(230.dp).fillMaxHeight()) {
                    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState())) {
                        ServerSummary(connected, serverUrl)
                        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(1.dp).background(Divider))
                        SettingCategories.forEach { item ->
                            SettingCategoryButton(item, item.key == category) { category = item.key }
                        }
                    }
                }
                GlassPanel(Modifier.weight(1f).fillMaxHeight()) {
                    SettingsPanel(category, connected, serverUrl, capabilitySummary, onChangeServer)
                }
            }
        }
        TvTopBar("settings", connected, serverUrl, onNavigate)
    }
}

@Composable
private fun ServerSummary(connected: Boolean, serverUrl: String) {
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        DeviceTile()
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(if (connected) "当前服务器" else "尚未连接", color = Foreground, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(if (connected) serverUrl.removePrefix("http://").removeSuffix("/") else "媒体库仍可浏览", color = Faint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (connected) Online else Color(0xFFA0A5AD)))
    }
}

@Composable
private fun SettingCategoryButton(item: SettingCategory, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, label = "category-scale")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .scale(scale)
            .clip(RoundedCornerShape(13.dp))
            .background(
                if (selected) Brush.verticalGradient(listOf(Color.White, Color(0xFFE8EBEE)))
                else Brush.linearGradient(listOf(if (focused) Color.White.copy(alpha = .12f) else Color.Transparent, Color.Transparent)),
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .focusable()
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(item.title, color = if (selected) Color(0xFF11171B) else Foreground, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(item.detail, color = if (selected) Color(0x9411171B) else Faint, fontSize = 9.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun SettingsPanel(
    category: String,
    connected: Boolean,
    serverUrl: String,
    capabilitySummary: String?,
    onChangeServer: () -> Unit,
) {
    val title: String
    val detail: String
    val rows: List<Triple<String, String, String>>
    when (category) {
        "subtitles" -> {
            title = "字幕"
            detail = "统一字幕语言和电视端显示效果。"
            rows = listOf(
                Triple("首选语言", "优先匹配媒体字幕", "跟随媒体"),
                Triple("自动启用", "由播放器和媒体轨道决定", "智能"),
                Triple("字幕大小", "适合客厅观看距离", "标准"),
                Triple("字幕样式", "使用播放器默认样式", "系统默认"),
            )
        }
        "display" -> {
            title = "显示"
            detail = "控制界面密度、背景和动效。"
            rows = listOf(
                Triple("界面缩放", "适配电视分辨率", "自动"),
                Triple("背景模式", "保持标题和控制清晰", "电影背景"),
                Triple("焦点动效", "缩放、亮度与阴影", "完整"),
                Triple("时间格式", "顶部状态区域", "24 小时"),
            )
        }
        "server" -> {
            title = "服务器"
            detail = if (connected) "当前电视与 LANtern 服务的连接信息。" else "添加服务器后即可同步媒体库。"
            rows = listOf(
                Triple("服务器地址", "LANtern PC", serverUrl.ifBlank { "未选择" }),
                Triple("连接状态", "当前授权状态", if (connected) "已连接" else "未连接"),
                Triple("设备名称", "服务器中的识别名称", "客厅电视"),
                Triple("播放能力", "连接时自动分析", capabilitySummary ?: "等待连接"),
            )
        }
        else -> {
            title = "播放"
            detail = "根据电视和网络自动选择最佳格式。"
            rows = listOf(
                Triple("播放质量", "优先直接播放", "自动"),
                Triple("播放计划", "Direct、Remux 或 Transcode", "自动协商"),
                Triple("失败恢复", "解码失败时重新规划", "自动降级"),
                Triple("播放控制", "左右键快退与快进", "已启用"),
            )
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PanelHeading(title, detail)
        Column(Modifier.padding(8.dp)) {
            rows.forEach { (label, hint, value) -> SettingRow(label, hint, value, valueColor = if (label == "连接状态" && connected) Online else Foreground.copy(alpha = .7f)) }
            if (category == "server") {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Divider))
                FocusSurface(
                    onClick = onChangeServer,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    background = Color.Transparent,
                    focusedBackground = Color.White.copy(alpha = .1f),
                ) {
                    Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Foreground), contentAlignment = Alignment.Center) { PlusGlyph(Color(0xFF11171B)) }
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(if (connected) "添加其他服务器" else "添加服务器", color = Foreground, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("自动发现或手动输入地址", color = Faint, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, hint: String, value: String, valueColor: Color) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(hint, color = Faint, fontSize = 9.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Text(value, color = valueColor, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Divider))
}

@DrawableRes
private fun artworkFor(index: Int): Int = Artwork[index % Artwork.size]

private fun displayTitle(fileName: String): String = fileName.substringBeforeLast('.', fileName)

private fun shortMeta(item: MediaItem): String {
    val resolution = if (item.width != null && item.height != null) "${item.width}×${item.height}" else null
    return listOfNotNull(item.videoCodec?.uppercase(), resolution, item.container.uppercase()).joinToString(" · ")
}
