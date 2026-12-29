package dev.losku.volna

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.decode.BitmapFactoryDecoder
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import java.io.File

val cream = Color(0xFFFFF8EE)
val soft = cream.copy(.72f)
val peach = Color(0xFFFFB787)
val ink = Color(0xFF211917)
val palette = darkColorScheme(
    primary = peach, onPrimary = ink, surface = ink,
    background = Color(0xFF100D0E), onSurface = cream, onBackground = cream,
    onSurfaceVariant = soft, outline = cream.copy(.32f), surfaceVariant = Color(0xFF534543)
)
val LocalAnimate = compositionLocalOf { true }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent {
            MaterialTheme(colorScheme = palette) {
                CompositionLocalProvider(LocalContentColor provides cream) { VolnaApp(viewModel()) }
            }
        }
    }
}

fun Modifier.glass(radius: Int = 32, depth: Float = .4f): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return clip(shape).background(Color(0xFF140F11).copy(alpha = depth))
        .background(Brush.linearGradient(listOf(cream.copy(.115f), cream.copy(.025f))))
        .border(1.dp, Brush.linearGradient(listOf(cream.copy(.32f), cream.copy(.075f), cream.copy(.17f))), shape)
}

fun Modifier.fluidPress(
    scalePressed: Float = .93f,
    stretchPressed: Float = 1.04f,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val animate = LocalAnimate.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) scalePressed else 1f,
        if (animate) spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow) else snap(),
        label = "FluidScale"
    )
    val stretch by animateFloatAsState(
        if (pressed && enabled) stretchPressed else 1f,
        if (animate) spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium) else snap(),
        label = "FluidStretch"
    )
    graphicsLayer {
        scaleX = scale * stretch
        scaleY = scale / stretch
    }.clickable(
        interactionSource = interaction,
        indication = LocalIndication.current,
        enabled = enabled,
        onClick = onClick
    )
}

@Composable
fun rememberPowerSaveMode(): Boolean {
    val context = LocalContext.current
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var powerSave by remember { mutableStateOf(power?.isPowerSaveMode == true) }
    DisposableEffect(context, power) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                powerSave = power?.isPowerSaveMode == true
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        onDispose { context.unregisterReceiver(receiver) }
    }
    return powerSave
}

@Composable
fun rememberStaticAwareModel(source: Any): Any {
    val animate = LocalAnimate.current
    val context = LocalContext.current
    return remember(source, animate) {
        if (source is DeviceCover) ImageRequest.Builder(context).data(source)
            .memoryCacheKey(source.uri.toString()).error(source.default).crossfade(animate).build()
        else if (animate) source
        else ImageRequest.Builder(context)
            .data(source)
            .decoderFactory(BitmapFactoryDecoder.Factory())
            .memoryCacheKey("${source}_static")
            .crossfade(false)
            .build()
    }
}

@Composable
fun Action(
    icon: ImageVector,
    label: String,
    glass: Boolean = false,
    size: Int = 24,
    color: Color = cream,
    click: () -> Unit
) {
    val animate = LocalAnimate.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) .84f else 1f,
        if (animate) spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow) else snap(),
        label = "ActionScale"
    )
    val stretch by animateFloatAsState(
        if (pressed) 1.08f else 1f,
        if (animate) spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium) else snap(),
        label = "ActionStretch"
    )
    IconButton(
        onClick = click,
        interactionSource = interaction,
        modifier = Modifier.size(48.dp).graphicsLayer {
            scaleX = scale * stretch
            scaleY = scale / stretch
        }
    ) {
        Box(if (glass) Modifier.size(44.dp).glass(depth = .24f) else Modifier, contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(size.dp), tint = color)
        }
    }
}

@Composable
fun LightButton(title: String, icon: ImageVector? = null, click: () -> Unit) {
    val animate = LocalAnimate.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) .91f else 1f,
        if (animate) spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow) else snap(),
        label = "LightScale"
    )
    val stretch by animateFloatAsState(
        if (pressed) 1.05f else 1f,
        if (animate) spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium) else snap(),
        label = "LightStretch"
    )
    Button(
        onClick = click,
        interactionSource = interaction,
        modifier = Modifier.graphicsLayer {
            scaleX = scale * stretch
            scaleY = scale / stretch
        },
        colors = ButtonDefaults.buttonColors(containerColor = cream, contentColor = ink),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Art(model: Any, modifier: Modifier, radius: Int = 14) {
    val shape = RoundedCornerShape(radius.dp)
    val resolved = rememberStaticAwareModel(model)
    AsyncImage(
        resolved, null,
        modifier.clip(shape).background(ink).border(1.dp, cream.copy(.16f), shape),
        contentScale = ContentScale.Crop
    )
}

@Composable
fun Label(value: String) {
    Text(value.uppercase(), fontSize = 11.sp, letterSpacing = 1.6.sp, color = soft, fontWeight = FontWeight.Medium)
}

@Composable
fun Line(text: String, size: Int = 16, color: Color = cream, weight: FontWeight = FontWeight.Normal) {
    Text(text, fontSize = size.sp, color = color, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun VolnaApp(vm: PlayerModel) {
    ObserveDeviceMusic(vm)
    val powerSave = rememberPowerSaveMode()
    val lifecycleOwner = LocalLifecycleOwner.current
    val active by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val animate = active.isAtLeast(Lifecycle.State.STARTED) && vm.animations && (!vm.ecoAuto || !powerSave)

    LaunchedEffect(vm.wallpapers, vm.wallInterval, animate, lifecycleOwner) {
        if (vm.wallpapers.size <= 1 || vm.wallInterval <= 0 || !animate) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(vm.wallInterval * 1000L)
                vm.wallIndex = (vm.wallIndex + 1) % vm.wallpapers.size
            }
        }
    }

    val item = vm.current
    val showing = vm.full && item != null
    val activeListBg = vm.library.byId[vm.playingListId]?.wallpaper
    val bg = (if (showing) (item?.wallpaper ?: activeListBg) else vm.playlist?.wallpaper) ?: vm.currentWallpaper
    val duration = if (animate) 330 else 0

    CompositionLocalProvider(LocalAnimate provides animate) {
        val bgModel = rememberStaticAwareModel(bg?.let(::File) ?: R.drawable.dusk)
        Box(Modifier.fillMaxSize().background(Color(0xff100c0c))) {
            Crossfade(bgModel, animationSpec = tween(duration), label = "Фон") { model ->
                AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(vm.dim * .72f),
                            Color.Black.copy(vm.dim * .58f),
                            Color.Black.copy((vm.dim + .29f).coerceAtMost(.95f))
                        )
                    )
                )
            )
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    showing,
                    transitionSpec = {
                        (fadeIn(tween(duration)) + slideInVertically(tween(duration)) { if (targetState) it / 8 else -it / 16 })
                            .togetherWith(fadeOut(tween(duration)))
                    },
                    label = "Плеер"
                ) { expanded ->
                    if (expanded && item != null) NowPlaying(vm, item) else Home(vm)
                }
            }
            Panels(vm)
        }
    }

    BackHandler(enabled = vm.sheet.isEmpty() && (showing || vm.searching || vm.listId != null || vm.tab != 0)) {
        when {
            showing -> vm.full = false
            vm.searching -> { vm.searching = false; vm.query = "" }
            vm.listId != null -> vm.listId = null
            else -> vm.tab = 0
        }
    }
}

@Composable
fun Home(vm: PlayerModel) {
    val list = vm.playlist
    val lib = vm.library
    val animate = LocalAnimate.current
    val tracks = remember(lib, vm.tab, list, vm.query) {
        (list?.let { lib.tracks(it.id) } ?: lib.entries.filter { it.category == vm.tab })
            .filter { vm.query.isBlank() || it.title.contains(vm.query, true) || it.artist.contains(vm.query, true) }
    }
    val add = {
        when {
            list != null -> { vm.target = list; vm.sheet = "select" }
            vm.tab == 1 -> vm.openEditor()
            else -> vm.sheet = "import"
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val compact = maxHeight < 500.dp
        Column(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (list != null) Action(Icons.Rounded.ArrowBack, "Назад", true) {
                    vm.listId = null; vm.query = ""; vm.searching = false
                } else {
                    Icon(Icons.Rounded.GraphicEq, null, Modifier.padding(start = 5.dp).size(28.dp))
                    Text("ВОЛНА", Modifier.padding(start = 7.dp), letterSpacing = 3.sp, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.weight(1f))
                Action(
                    icon = if (animate) Icons.Rounded.AutoAwesome else Icons.Rounded.Bolt,
                    label = if (vm.animations) "Остановить анимации" else "Включить анимации",
                    glass = true,
                    color = if (animate) cream else peach
                ) { vm.toggleAnimations() }
                Spacer(Modifier.width(6.dp))
                if (lib.entries.isNotEmpty()) {
                    Action(Icons.Rounded.Search, "Поиск", true) { vm.searching = !vm.searching; vm.query = "" }
                    Spacer(Modifier.width(6.dp))
                }
                if (list != null) Action(Icons.Outlined.Edit, "Изменить плейлист", true) { vm.openEditor(list) }
                else Action(Icons.Outlined.Settings, "Настройки", true) { vm.sheet = "settings" }
            }
            if (vm.searching) OutlinedTextField(
                vm.query, { vm.query = it }, Modifier.fillMaxWidth(),
                placeholder = { Text("Название или исполнитель") }, singleLine = true, shape = CircleShape,
                trailingIcon = { Action(Icons.Rounded.Close, "Закрыть поиск") { vm.searching = false; vm.query = "" } }
            )
            if (vm.importing.isNotEmpty() || vm.scanning) {
                Line(vm.importing.ifEmpty { vm.scanStatus }, 14)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            val empty = tracks.isEmpty() && vm.query.isBlank()
            val state = rememberLazyListState()
            LaunchedEffect(vm.tab, list?.id, vm.query) { state.scrollToItem(0) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, contentPadding = PaddingValues(bottom = 10.dp)) {
                item {
                    Row(
                        Modifier.padding(start = 5.dp, top = if (compact) 4.dp else 25.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (list != null) {
                            Art(list.artwork, Modifier.size(62.dp))
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                list?.title ?: categories[vm.tab],
                                fontSize = if (list != null) 26.sp else 34.sp,
                                lineHeight = 39.sp, letterSpacing = (-1).sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                            if (list != null && list.description.isNotBlank()) Text(list.description, color = soft, fontSize = 14.sp)
                        }
                        if (!empty) Action(Icons.Rounded.Add, "Добавить", true, click = add)
                    }
                }
                when {
                    vm.loading -> item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                    empty -> item { Welcome(vm.tab, list != null, compact, add) }
                    tracks.isEmpty() -> item { Text("Ничего не найдено", Modifier.padding(8.dp), color = soft) }
                    else -> {
                        if (vm.tab != 1 || list != null) item {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Label("Файлов  ·  ${tracks.size}")
                                Spacer(Modifier.weight(1f))
                                LightButton("Слушать", Icons.Rounded.PlayArrow) { vm.play(tracks, 0) }
                            }
                        }
                        itemsIndexed(tracks, key = { _, e -> e.id }) { idx, e ->
                            EntryRow(vm, e) {
                                if (e.playlist) { vm.listId = e.id; vm.searching = false; vm.query = "" }
                                else vm.play(tracks, idx)
                            }
                        }
                    }
                }
            }
            vm.current?.let { Mini(vm, it) }
            Navigation(vm, compact)
        }
    }
}

@Composable
fun Welcome(tab: Int, inside: Boolean, compact: Boolean, add: () -> Unit) {
    val lists = tab == 1
    val title = when {
        inside -> "Добавьте треки"
        lists -> "Первый плейлист"
        tab == 2 -> "Ваши аудиокниги"
        tab == 3 -> "Другие записи"
        else -> "Ваша музыка"
    }
    val subtitle = when {
        inside -> "Выберите файлы из медиатеки"
        lists -> "Соберите любимые записи в одном месте"
        tab == 2 -> "Плеер запомнит, где вы остановились"
        tab == 3 -> "Подкасты, лекции и голосовые заметки"
        else -> "Добавьте файлы или папку с устройства"
    }
    Column(
        Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 40.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!compact) {
            val s = if (inside) 110.dp else 152.dp
            Box(Modifier.height(s + 52.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                for (n in listOf(-1, 1, 0)) {
                    Art(
                        fallback[(tab + n + 5) % 5],
                        Modifier.offset(s * .42f * n, if (n == 0) 0.dp else 10.dp)
                            .rotate(13f * n).size(if (n == 0) s else s * .87f).shadow(18.dp, RoundedCornerShape(20.dp)),
                        20
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        Text(title, fontSize = 25.sp, letterSpacing = (-.5).sp)
        Text(subtitle, Modifier.padding(horizontal = 6.dp, vertical = 10.dp), textAlign = TextAlign.Center, color = soft, fontSize = 15.sp)
        Spacer(Modifier.height(16.dp))
        LightButton(
            if (lists && !inside) "Создать плейлист" else if (inside) "Выбрать треки" else "Добавить аудио",
            Icons.Rounded.Add, add
        )
    }
}

@Composable
fun EntryRow(vm: PlayerModel, e: Entry, click: () -> Unit) {
    val active = e.id == vm.currentId
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (active) cream.copy(.115f) else Color.Transparent)
            .fluidPress(scalePressed = .97f, stretchPressed = 1.015f, onClick = click)
            .padding(start = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(e.artwork, Modifier.size(55.dp), 12)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Line(e.title, 16, if (active) peach else cream, FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Line(
                if (e.playlist) "Файлов  ·  ${vm.library.members[e.id].orEmpty().size}"
                else e.artist.ifBlank { categories[e.category] },
                14, soft
            )
        }
        if (active && vm.playing) Icon(Icons.Rounded.GraphicEq, "Сейчас играет", tint = peach)
        else if (!e.playlist) Line(clock(e.duration), 13, soft)
        Action(Icons.Rounded.MoreHoriz, "Меню файла") { vm.target = e; vm.sheet = "options" }
    }
}

@Composable
fun Navigation(vm: PlayerModel, compact: Boolean) {
    val icons = listOf(Icons.Outlined.MusicNote, Icons.Outlined.QueueMusic, Icons.Outlined.Headphones, Icons.Outlined.Widgets)
    val animate = LocalAnimate.current
    Row(Modifier.padding(top = 6.dp, bottom = if (compact) 0.dp else 10.dp).fillMaxWidth().glass(36, .58f).padding(5.dp)) {
        icons.forEachIndexed { index, icon ->
            val selected = index == vm.tab
            val shade by animateColorAsState(
                if (selected) cream.copy(.17f) else Color.Transparent,
                tween(if (animate) 250 else 0), label = "Раздел"
            )
            Column(
                Modifier.weight(1f).clip(CircleShape).background(shade)
                    .fluidPress(scalePressed = .90f, stretchPressed = 1.05f) {
                        vm.tab = index; vm.listId = null; vm.searching = false; vm.query = ""
                    }
                    .padding(vertical = if (compact) 8.dp else 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, categories[index], Modifier.size(23.dp), tint = if (selected) cream else soft)
                if (!compact) Text(
                    if (index == 2) "Книги" else categories[index],
                    fontSize = 11.sp, color = if (selected) cream else soft,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
