package dev.losku.volna

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Panels(vm: PlayerModel) {
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) vm.importAudio(it) }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { if (it != null) vm.importAudio(emptyList(), it) }
    val picture = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) vm.loadImage(it) }
    val choose: (String) -> Unit = { vm.pick = it; picture.launch(arrayOf("image/*")) }
    if (vm.sheet.isEmpty()) return
    val target = vm.target
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !vm.imageBusy }
    )
    ModalBottomSheet(
        onDismissRequest = {
            if (!vm.imageBusy) {
                if (vm.sheet == "edit") vm.closeEditor() else vm.sheet = ""
            }
        },
        sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainer, contentColor = foreground,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        key(vm.sheet) {
            val box = Modifier.fillMaxWidth().padding(horizontal = 22.dp).navigationBarsPadding().padding(bottom = 18.dp)
            if (vm.sheet == "select" && target != null) {
                Selection(vm, target, box)
            } else Column(box.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (vm.sheet) {
                    "import" -> {
                        Heading("Добавить аудио")
                        if(vm.tab==0) ScanOption(vm)
                        Option(Icons.Outlined.AudioFile, "Выбрать файлы", "Можно выбрать сразу несколько") {
                            files.launch(arrayOf("audio/*", "application/ogg", "application/x-m4b"))
                        }
                        Option(Icons.Outlined.FolderOpen, "Выбрать папку", "Включая вложенные папки") { folder.launch(null) }
                        Option(Icons.Outlined.CloudDownload, "Импорт из Spotify", "Экспериментальная функция · есть сбои") {
                            vm.sheet = "spotify"
                        }
                        Text("Раздел «${categories[vm.tab]}». Исходные файлы останутся на устройстве.", color = muted, fontSize = 14.sp)
                    }
                    "spotify" -> SpotifyImportSheet(vm)
                    "settings" -> Settings(vm, choose)
                    "theme" -> ThemePicker(vm)
                    "recognize" -> RecognitionPanel(vm)
                    "speed" -> Speed(vm)
                    "eq" -> Equalizer(vm)
                    "edit" -> Editor(vm, choose)
                    "options" -> target?.let { e ->
                        Heading(e.title)
                        if (e.description.isNotBlank()) Text(e.description, color = muted)
                        Option(Icons.Outlined.Edit, if (e.playlist) "Изменить плейлист" else "Настройки файла", "Обложка, фон и описание") {
                            vm.openEditor(e)
                        }
                        Option(Icons.Rounded.PlaylistAdd, if (e.playlist) "Выбрать треки" else "В плейлист") { vm.sheet = "select" }
                        val list = vm.playlist
                        if (!vm.full && !e.playlist && list != null)
                            Option(Icons.Rounded.PlaylistRemove, "Убрать из плейлиста") {
                                vm.member(list.id, e.id, false); vm.sheet = ""
                            }
                        Option(Icons.Outlined.Delete, if (e.playlist) "Удалить плейлист" else "Убрать из медиатеки") { vm.sheet = "remove" }
                    }
                    "remove" -> target?.let { e ->
                        Heading(if (e.playlist) "Удалить плейлист?" else "Убрать из медиатеки?")
                        Text("«${e.title}»\nИсходные файлы останутся на устройстве. Оформление и описание будут удалены.", color = muted)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { vm.sheet = "" }) { Text("Отмена") }
                            LightButton("Удалить") { vm.remove(e) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Heading(title: String) {
    Text(
        title, Modifier.padding(bottom = 4.dp), fontSize = 25.sp, lineHeight = 30.sp,
        letterSpacing = (-.4).sp, maxLines = 3, overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun Option(icon: ImageVector, title: String, subtitle: String = "", click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .fluidPress(scalePressed = .97f, stretchPressed = 1.015f, onClick = click)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = accent)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, fontSize = 17.sp)
            if (subtitle.isNotEmpty()) Text(subtitle, color = muted, fontSize = 13.sp)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = muted)
    }
}

@Composable
private fun Selection(vm: PlayerModel, target: Entry, modifier: Modifier) {
    val values = if (target.playlist) vm.library.entries.filterNot { it.playlist } else vm.library.playlists
    Column(modifier) {
        Heading(if (target.playlist) "Треки плейлиста" else "В плейлист")
        if (!target.playlist) Option(Icons.Rounded.Add, "Новый плейлист") { vm.openEditor() }
        if (values.isEmpty()) Text(
            if (target.playlist) "Сначала добавьте аудио в медиатеку"
            else "При создании плейлиста этот файл будет добавлен в него.",
            color = muted
        )
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(values, key = { it.id }) { e ->
                val list = if (target.playlist) target.id else e.id
                val track = if (target.playlist) e.id else target.id
                val selected = track in vm.library.members[list].orEmpty()
                Row(
                    Modifier.fillMaxWidth().clickable { vm.member(list, track, !selected) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Art(e.artwork, Modifier.size(46.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Line(e.title)
                        if (e.artist.isNotBlank()) Line(e.artist, 13, muted)
                    }
                    Checkbox(selected, { vm.member(list, track, it) })
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        LightButton("Готово") { vm.sheet = "" }
    }
}

@Composable
private fun Picture(vm: PlayerModel, title: String, key: String, path: String?, sample: Any, choose: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().glass(16)
            .fluidPress(scalePressed = .97f, stretchPressed = 1.015f, enabled = !vm.imageBusy) { choose(key) }
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(sample, Modifier.size(52.dp), 10)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Line(title)
            Line(if (path == null) "Выбрать изображение" else "Заменить", 13, muted)
        }
        if (path != null) Action(Icons.Rounded.Close, "Сбросить", color = muted) {
            if (!vm.imageBusy) { vm.pick = key; vm.image(null) }
        } else Icon(Icons.Rounded.Add, null, Modifier.padding(end = 8.dp))
    }
}

@Composable
private fun Limits(vm: PlayerModel) {
    if (vm.imageBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Text("JPEG, PNG, WebP до 12 МБ и 32 Мп. GIF и анимация до 8 МБ и 2,1 Мп.", color = muted, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
private fun Editor(vm: PlayerModel, choose: (String) -> Unit) {
    val e = vm.draft
    Heading(if (e.playlist) "Плейлист" else "Настройки файла")
    OutlinedTextField(
        e.title, { vm.draft = e.copy(title = it.take(200)) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Название") }, shape = RoundedCornerShape(16.dp)
    )
    if (!e.playlist) {
        OutlinedTextField(
            e.artist, { vm.draft = e.copy(artist = it.take(200)) }, Modifier.fillMaxWidth(),
            label = { Text("Исполнитель или автор") }, singleLine = true, shape = RoundedCornerShape(16.dp)
        )
        Choices(listOf("Песни", "Книги", "Остальное"), listOf(0, 2, 3).indexOf(e.category)) {
            vm.draft = e.copy(category = listOf(0, 2, 3)[it])
        }
    }
    OutlinedTextField(
        e.description, { vm.draft = e.copy(description = it.take(4000)) }, Modifier.fillMaxWidth(),
        label = { Text("Описание") }, maxLines = 5, shape = RoundedCornerShape(16.dp)
    )
    Picture(vm, "Обложка", "cover", e.cover, e.artwork, choose)
    Picture(
        vm, "Задний план", "background", e.wallpaper,
        (e.wallpaper ?: vm.currentWallpaper)?.let(::File) ?: R.drawable.dusk, choose
    )
    Limits(vm)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = { vm.closeEditor() }, enabled = !vm.imageBusy) { Text("Отмена") }
        LightButton("Сохранить") {
            if (e.title.isBlank()) vm.message("Введите название") else if (!vm.imageBusy) vm.commit()
        }
    }
}

@Composable
private fun Choices(labels: List<String>, index: Int, onChoice: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        labels.forEachIndexed { i, name ->
            FilterChip(
                selected = i == index, onClick = { onChoice(i) }, label = { Text(name) }, shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = buttonFill, selectedLabelColor = ink)
            )
        }
    }
}

@Composable
private fun Toggle(title: String, value: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp))
        Switch(value, set)
    }
}

@Composable
private fun Settings(vm: PlayerModel, choose: (String) -> Unit) {
    Heading("Настройки")
    ScanOption(vm)
    Option(Icons.Rounded.GraphicEq, "Узнать трек", "Офлайн по своей медиатеке") { vm.sheet = "recognize" }
    Label("Оформление и фоны")
    Option(Icons.Rounded.Palette, "Цвет интерфейса", themeName(vm.uiHue)) { vm.sheet = "theme" }
    if (vm.wallpapers.isEmpty()) {
        Picture(vm, "Общий фон", "wall", null, R.drawable.dusk, choose)
    } else {
        vm.wallpapers.forEachIndexed { index, path ->
            val current = index == vm.wallIndex % vm.wallpapers.size
            Row(
                Modifier.fillMaxWidth().glass(16)
                    .fluidPress(scalePressed = .97f, stretchPressed = 1.015f) { vm.wallIndex = index }
                    .padding(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Art(File(path), Modifier.size(52.dp), 10)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Line("Фон ${index + 1}", color = if (current) accent else foreground)
                    Line(if (current) "Показывается сейчас" else "Нажмите для просмотра", 13, muted)
                }
                Action(Icons.Rounded.Close, "Удалить фон", color = muted) {
                    if (!vm.imageBusy) vm.removeWallpaper(path)
                }
            }
        }
        Option(Icons.Rounded.AddPhotoAlternate, "Добавить ещё фон", "Фоны могут сменяться автоматически") {
            if (!vm.imageBusy) choose("wall")
        }
    }
    if (vm.wallpapers.size > 1) {
        Text("Смена фона со временем")
        val intervals = listOf(0, 15, 30, 60, 300)
        val labels = listOf("Не менять", "15 с", "30 с", "1 мин", "5 мин")
        Choices(labels, intervals.indexOf(vm.wallInterval)) {
            vm.wallInterval = intervals[it]
            vm.settings()
        }
    }
    Limits(vm)
    Text("Затемнение  ·  ${(vm.dim * 100).roundToInt()} %")
    Slider(vm.dim, { vm.dim = it }, valueRange = .2f.. .85f, onValueChangeFinished = { vm.settings() })
    Toggle("Анимации и живые фоны (GIF)", vm.animations) { vm.animations = it; vm.settings() }
    Toggle("Останавливать при экономии заряда", vm.ecoAuto) { vm.ecoAuto = it; vm.settings() }
    HorizontalDivider(color = foreground.copy(.15f))
    Label("Воспроизведение")
    Option(Icons.Rounded.Tune, "Эквалайзер", if (vm.tone.enabled) "Включён" else "Выключен") { vm.sheet = "eq" }
    Option(Icons.Rounded.Speed, "Скорость", speedText(vm.speed)) { vm.sheet = "speed" }
    Toggle("Запоминать позицию в книгах", vm.resume) { vm.resume = it; vm.settings() }
    Text("Шаг перемотки")
    val options = listOf(5, 10, 15, 30)
    Choices(options.map { "$it с" }, options.indexOf(vm.jump)) { vm.jump = options[it]; vm.settings() }
}

@Composable
private fun Speed(vm: PlayerModel) {
    Heading("Скорость  ·  ${speedText(vm.speed)}")
    Slider(vm.speed, { vm.adjustSpeed((it * 20).roundToInt() / 20f) }, valueRange = .5f..2f, steps = 29)
    val options = listOf(.5f, 1f, 1.25f, 1.5f, 2f)
    Choices(options.map(::speedText), options.indexOf(vm.speed)) { vm.adjustSpeed(options[it]) }
    LightButton("Готово") { vm.sheet = "" }
}

@Composable
private fun Equalizer(vm: PlayerModel) {
    val tone = vm.tone
    Heading("Эквалайзер")
    Toggle("Обработка звука", tone.enabled) { vm.adjustTone(tone.copy(enabled = it)) }
    Choices(profiles.keys.toList(), profiles.values.indexOf(tone.gains)) {
        vm.adjustTone(Tone(true, profiles.values.elementAt(it)))
    }
    frequencies.forEachIndexed { index, hz ->
        val value = tone.gains[index]
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (hz < 1000) "$hz Гц" else "${hz / 1000f} кГц".replace(".0 ", " ").replace('.', ','),
                Modifier.width(72.dp), fontSize = 14.sp
            )
            Slider(
                value.toFloat(),
                { level ->
                    val gains = tone.gains.toMutableList()
                    gains[index] = level.roundToInt()
                    vm.adjustTone(Tone(true, gains))
                },
                Modifier.weight(1f), valueRange = -12f..12f, steps = 23
            )
            Text((if (value > 0) "+" else "") + "$value дБ", Modifier.width(58.dp), textAlign = TextAlign.End, fontSize = 14.sp)
        }
    }
    Text("При усилении частот плеер снижает общий уровень, чтобы уменьшить искажения.", color = muted, fontSize = 13.sp)
    LightButton("Готово") { vm.sheet = "" }
}

@Composable
private fun SpotifyImportSheet(vm: PlayerModel) {
    var url by remember { mutableStateOf("") }
    Heading("Импорт из Spotify")
    Text("Импорт пока работает нестабильно. Ссылка или сведения о треке могут передаваться сторонним сервисам Odesli, Cobalt и Piped.", color = muted, fontSize = 14.sp)
    OutlinedTextField(
        value = url,
        onValueChange = { url = it },
        enabled = vm.spotifyProgress.isEmpty(),
        placeholder = { Text("https://open.spotify.com/...", color = muted.copy(alpha = 0.5f)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = foreground,
            unfocusedTextColor = foreground,
            focusedBorderColor = accent,
            unfocusedBorderColor = foreground.copy(0.3f)
        )
    )
    if (vm.spotifyProgress.isNotEmpty()) {
        Text(vm.spotifyProgress, color = accent, fontSize = 13.sp)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { vm.sheet = "" }) { Text("Отмена", color = muted) }
            Spacer(Modifier.width(8.dp))
            LightButton("Импортировать") {
                vm.importSpotify(url)
            }
        }
    }
}
