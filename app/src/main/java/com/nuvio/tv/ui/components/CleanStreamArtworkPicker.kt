package com.nuvio.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.components.TouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.cleanstream.ArtworkKind
import com.nuvio.tv.core.cleanstream.ArtworkOption
import com.nuvio.tv.core.cleanstream.CleanStreamArtwork
import com.nuvio.tv.core.cleanstream.CleanText
import kotlinx.coroutines.launch

/**
 * NuvioTv-Clean: the editor's picker for another poster or backdrop (opened from the
 * poster menu). It shows the pictures TMDB has for the title; OK on one makes it the
 * picture everyone sees. Back closes it without changing anything.
 */
@Composable
fun CleanStreamArtworkPicker() {
    val request by CleanStreamArtwork.picker.collectAsState()
    val current = request ?: return
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var options by remember(current) { mutableStateOf<List<ArtworkOption>?>(null) }
    var failed by remember(current) { mutableStateOf(false) }
    var saving by remember(current) { mutableStateOf(false) }
    val isPoster = current.kind == ArtworkKind.POSTER

    LaunchedEffect(current) {
        val loaded = CleanStreamArtwork.options(context, current.contentId)
        if (loaded == null) failed = true
        else options = if (isPoster) loaded.first else loaded.second
    }

    Dialog(
        onDismissRequest = { CleanStreamArtwork.closePicker() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp)
                .background(Color(0xFF12171F), shape)
                .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (isPoster) CleanText.t("Choose a poster: ${current.title}", "اختر ملصقاً: ${current.title}")
                else CleanText.t("Choose a background: ${current.title}", "اختر خلفية: ${current.title}"),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = CleanText.t(
                    "Everyone using Nuvio Clean will see the picture you choose. Back closes without changes.",
                    "كل من يستخدم نوفيو كلين سيرى الصورة التي تختارها. زر الرجوع يغلق دون تغيير.",
                ),
                color = Color(0xFFB4BFCE),
                fontSize = 14.sp,
            )
            val list = options
            when {
                failed -> Text(
                    CleanText.t("Couldn't load the pictures. Check the connection and your editor key.", "تعذر تحميل الصور. تحقق من الاتصال ومفتاح المحرر."),
                    color = Color(0xFFFF8E8E),
                    fontSize = 16.sp,
                )
                list == null -> Text(CleanText.t("Loading pictures…", "جارٍ تحميل الصور…"), color = Color.White, fontSize = 16.sp)
                list.isEmpty() -> Text(CleanText.t("No other pictures for this title.", "لا توجد صور أخرى لهذا العنوان."), color = Color.White, fontSize = 16.sp)
                else -> {
                    val firstFocus = remember(current) { FocusRequester() }
                    LaunchedEffect(list) { runCatching { firstFocus.requestFocus() } }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (isPoster) 6 else 3),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        itemsIndexed(list, key = { _, option -> option.url }) { index, option ->
                            ArtworkTile(
                                option = option,
                                isPoster = isPoster,
                                modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                                onClick = {
                                    if (saving) return@ArtworkTile
                                    saving = true
                                    scope.launch {
                                        val ok = CleanStreamArtwork.choose(context, current.contentId, current.kind, option.url)
                                        android.widget.Toast.makeText(
                                            context,
                                            if (ok) CleanText.t("Changed for everyone", "تم التغيير للجميع")
                                            else CleanText.t("Could not save. Check the connection and your editor key.", "تعذر الحفظ. تحقق من الاتصال ومفتاح المحرر."),
                                            android.widget.Toast.LENGTH_LONG,
                                        ).show()
                                        saving = false
                                        if (ok) CleanStreamArtwork.closePicker()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtworkTile(option: ArtworkOption, isPoster: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(if (isPoster) 2f / 3f else 16f / 9f)
            .clip(shape)
            .background(Color(0xFF1E2633))
            .border(if (focused) 3.dp else 1.dp, if (focused) Color(0xFF3FD0C9) else Color.White.copy(alpha = 0.15f), shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = option.preview,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
