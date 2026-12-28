package dev.losku.volna
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToLong

fun clock(milliseconds: Long): String {
    val total = milliseconds.coerceAtLeast(0) / 1000
    return if (total >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
    else String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60)
}

fun speedText(value: Float) = value.toString().removeSuffix(".0").replace('.', ',') + "×"

@Composable
fun PlayPause(vm: PlayerModel, large: Boolean, compact: Boolean = false) {
    val animate = LocalAnimate.current
    val size = if (compact) 60.dp else if (large) 76.dp else 44.dp
    val cornerPercent by animateIntAsState(
        targetValue = if (vm.playing) 28 else 50,
        animationSpec = if (animate) spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ) else snap(),
        label = "PlayShape"
    )
    val shape = RoundedCornerShape(cornerPercent)
    Box(
        Modifier.size(size).clip(shape).background(cream)
            .fluidPress(scalePressed = .86f, stretchPressed = 1.08f) { vm.toggle() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (vm.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (vm.playing) "Пауза" else "Воспроизвести",
            Modifier.size(size * .57f), tint = ink
        )
    }
}

@Composable
fun Mini(vm: PlayerModel, item: Entry) {
    Row(
        Modifier.fillMaxWidth().glass(22, .6f)
            .fluidPress(scalePressed = .97f, stretchPressed = 1.02f) { vm.full = true }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(item.artwork, Modifier.size(46.dp), 13)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Line(item.title, 15, cream, FontWeight.Medium)
            Line(item.artist.ifBlank { categories[item.category] }, 13, soft)
        }
        PlayPause(vm, false)
        Action(Icons.Rounded.SkipNext, "Дальше") { vm.player?.seekToNextMediaItem() }
    }
}

@Composable
fun NowPlaying(vm: PlayerModel, item: Entry) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val wide = maxWidth > maxHeight && maxWidth >= 540.dp
        val edge = minOf(maxWidth * .8f, maxHeight - 416.dp, 450.dp).coerceAtLeast(140.dp)
        val wideEdge = minOf(maxWidth * .38f, maxHeight - 100.dp).coerceAtLeast(100.dp)
        val gap = ((maxHeight - edge - 410.dp) / 2).coerceIn(18.dp, 90.dp)
        Column(Modifier.widthIn(max = 1000.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = if (wide) 0.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Action(Icons.Rounded.KeyboardArrowDown, "Свернуть", true, 30) { vm.full = false }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (wide) QuickSettings(vm) else Label("Сейчас играет")
                }
                Action(Icons.Rounded.MoreHoriz, "Меню файла", true) { vm.target = item; vm.sheet = "options" }
            }
            if (wide) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(.88f).padding(14.dp), contentAlignment = Alignment.Center) {
                        Album(item, wideEdge)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Controls(vm, item, compact = true)
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(gap))
                    Album(item, edge)
                    Spacer(Modifier.height(gap))
                    Box(Modifier.widthIn(max = 520.dp)) { Controls(vm, item) }
                }
            }
        }
    }
}

@Composable
private fun Album(item: Entry, edge: Dp) {
    val animate = LocalAnimate.current
    Crossfade(item.artwork, animationSpec = tween(if (animate) 340 else 0), label = "Обложка") {
        Art(it, Modifier.size(edge).shadow(28.dp, RoundedCornerShape(24.dp)), 24)
    }
}

@Composable
private fun Controls(vm: PlayerModel, item: Entry, compact: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            item.title, fontSize = if (compact) 22.sp else 26.sp, lineHeight = if (compact) 26.sp else 30.sp,
            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, letterSpacing = (-.6).sp, fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(if (compact) 2.dp else 6.dp))
        Line(item.artist.ifBlank { categories[item.category] }, 16, soft)
        Timeline(vm, item)
        Row(
            Modifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Jump(vm, false)
            Action(Icons.Rounded.SkipPrevious, "Предыдущий", size = 36) {
                vm.player?.let { if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem() else it.seekTo(0) }
            }
            PlayPause(vm, true, compact)
            Action(Icons.Rounded.SkipNext, "Следующий", size = 36) { vm.player?.seekToNextMediaItem() }
            Jump(vm, true)
        }
        if (!compact) QuickSettings(vm)
        if (item.description.isNotBlank()) Text(item.description, Modifier.padding(16.dp), color = soft, textAlign = TextAlign.Center)
    }
}

@Composable
private fun QuickSettings(vm: PlayerModel) {
    val animate = LocalAnimate.current
    Row(
        Modifier.widthIn(max = 350.dp).fillMaxWidth().glass(36, .33f).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        Action(Icons.Rounded.Shuffle, "Вперемешку", color = if (vm.shuffle) peach else soft) {
            vm.player?.shuffleModeEnabled = !vm.shuffle
        }
        TextButton(
            onClick = { vm.sheet = "speed" },
            modifier = Modifier.clip(CircleShape)
        ) { Line(speedText(vm.speed), 16) }
        Action(Icons.Rounded.Tune, "Эквалайзер", color = if (vm.tone.enabled) peach else soft) { vm.sheet = "eq" }
        Action(
            if (vm.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            "Повтор", color = if (vm.repeatMode != 0) peach else soft
        ) {
            vm.player?.repeatMode = when (vm.repeatMode) { 0 -> 2; 2 -> 1; else -> 0 }
        }
        Action(
            if (animate) Icons.Rounded.AutoAwesome else Icons.Rounded.Bolt,
            if (vm.animations) "Остановить анимации" else "Включить анимации",
            color = if (animate) soft else peach
        ) { vm.toggleAnimations() }
    }
}

@Composable
private fun Jump(vm: PlayerModel, forward: Boolean) {
    val animate = LocalAnimate.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) .84f else 1f,
        if (animate) spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow) else snap(),
        label = "JumpScale"
    )
    val tilt by animateFloatAsState(
        if (pressed) (if (forward) 14f else -14f) else 0f,
        if (animate) spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium) else snap(),
        label = "JumpTilt"
    )
    IconButton(
        onClick = { vm.skip(if (forward) vm.jump else -vm.jump) },
        interactionSource = interaction,
        modifier = Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            rotationZ = tilt
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                if (forward) Icons.Rounded.RotateRight else Icons.Rounded.RotateLeft,
                (if (forward) "Вперёд " else "Назад ") + vm.jump + " секунд",
                Modifier.size(36.dp), tint = soft
            )
            Text(vm.jump.toString(), Modifier.offset(y = 2.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Timeline(vm: PlayerModel, item: Entry) {
    val p = vm.player ?: return
    var duration by remember(item.id) { mutableLongStateOf(item.duration) }
    var position by remember(item.id) { mutableLongStateOf(p.currentPosition) }
    var scrub by remember(item.id) { mutableStateOf<Float?>(null) }
    LaunchedEffect(p, item.id, vm.playing) {
        while (true) {
            if (p.duration > 0) duration = p.duration
            position = p.currentPosition
            delay(if (vm.playing) 300 else 800)
        }
    }
    val ratio = scrub ?: (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    Slider(
        modifier = Modifier.semantics { contentDescription = "Позиция трека" },
        value = ratio, onValueChange = { scrub = it }, enabled = duration > 0,
        onValueChangeFinished = {
            // Tap and release can occur before Compose recomposes with the new ratio.
            scrub?.let { target ->
                position = (target.toDouble() * duration).roundToLong()
                p.seekTo(position)
            }
            scrub = null
        },
        thumb = { Box(Modifier.size(13.dp).background(cream, CircleShape)) },
        track = {
            Box(Modifier.fillMaxWidth().height(4.dp).background(cream.copy(.26f), CircleShape)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).background(cream, CircleShape))
            }
        }
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Line(clock((ratio * duration).roundToLong()), 13, soft)
        Line(clock(duration), 13, soft)
    }
}
