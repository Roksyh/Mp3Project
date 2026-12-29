package dev.losku.volna

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePicker(vm: PlayerModel) {
    val hue = vm.uiHue
    // Keep dragging in memory. Persist the final value even if the sheet closes mid-gesture.
    DisposableEffect(vm) { onDispose { vm.saveHue() } }
    fun choose(value: Int) {
        vm.uiHue = value
        vm.saveHue()
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Action(Icons.AutoMirrored.Rounded.ArrowBack, "К настройкам") { vm.sheet = "settings" }
        Heading("Цвет интерфейса")
    }
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val rows = remember { themes.entries.chunked(4) }
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { (value, name) ->
                    val selected = hue == value
                    val scale by animateFloatAsState(
                        if (selected) 1f else .91f,
                        if (LocalAnimate.current) spring(stiffness = 540f) else snap(), label = "Цвет темы"
                    )
                    val gradient = remember(value) {
                        Brush.linearGradient(listOf(themeColor(value, .95f, .8f), themeColor(value, .72f, .43f)))
                    }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                            .selectable(selected, role = Role.RadioButton) { choose(value) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.size(52.dp).scale(scale)
                                .border(2.dp, if (selected) accent else Color.Transparent, CircleShape)
                                .padding(5.dp).background(gradient, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) Icon(Icons.Rounded.Check, null, tint = ink)
                        }
                        Text(name, fontSize = 13.sp, color = if (selected) accent else foreground,
                            textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().glass(22).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Свой оттенок", Modifier.weight(1f))
            Text(if (hue < 0) themeName(hue) else "$hue°", color = accent)
        }
        val spectrum = remember {
            Brush.horizontalGradient((0..360 step 30).map { themeColor(it, .90f, .68f) })
        }
        Slider(
            value = if (hue < 0) 24f else hue.toFloat(),
            onValueChange = { vm.uiHue = it.roundToInt() },
            valueRange = 0f..360f,
            onValueChangeFinished = vm::saveHue,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = "Оттенок интерфейса"
                stateDescription = themeName(hue)
            },
            thumb = {
                Box(Modifier.size(24.dp).border(3.dp, Color.White, CircleShape)
                    .background(themeColor(hue, .9f, .68f), CircleShape))
            },
            track = { Box(Modifier.fillMaxWidth().height(10.dp).background(spectrum, CircleShape)) }
        )
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { choose(SUNSET) }, enabled = hue != SUNSET) { Text("Сбросить") }
        LightButton("Готово") { vm.sheet = "" }
    }
}
