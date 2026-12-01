package com.nuvio.tv.ui.screens.profile

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/*
 * NuvioTv-Clean: the PIN screen's background, three strips of film posters sliding
 * slowly like film through a projector (the owner's idea), dimmed so the dial stays
 * the focus. The posters are family films from the skip server's TMDB "Family" row,
 * so nothing unsuitable shows on a lock screen children see. With no connection the
 * background simply stays plain.
 */

private val PosterWidth = 92.dp
private val PosterHeight = 138.dp
private val PosterGap = 10.dp
private val SprocketBand = 14.dp
private const val ROW_SECONDS = 70

/**
 * The film ids behind the profile screen, loaded once per app run: family films mixed
 * with new action and drama films rated PG or PG-13 (the owner's choice). Films the
 * server lists as not for children are left out.
 */
private object PinBackdropPosters {
    @Volatile var ids: List<String>? = null

    private val ROWS = listOf("Family", "Action (PG-13)", "Drama (PG-13)")

    suspend fun load(serverUrl: String): List<String> {
        ids?.let { return it }
        val lists = withContext(Dispatchers.IO) {
            ROWS.map { row -> loadRow(serverUrl, row) }
        }
        // Take turns from each row so the strips show a mix, not one kind after another
        val mixed = mutableListOf<String>()
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) {
            for (list in lists) list.getOrNull(i)?.let { if (it !in mixed) mixed += it }
        }
        val loaded = mixed
            .filterNot { com.nuvio.tv.core.cleanstream.CleanStreamChildrenFilter.isNotForChildren(it) }
            .take(45)
        if (loaded.isNotEmpty()) ids = loaded
        return loaded
    }

    private fun loadRow(serverUrl: String, row: String): List<String> = runCatching {
        val genre = java.net.URLEncoder.encode(row, "UTF-8").replace("+", "%20")
        val connection = URL("${serverUrl.trimEnd('/')}/catalog/movie/cleanstream-discover/genre=$genre.json")
            .openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
            if (connection.responseCode != 200) return@runCatching emptyList()
            val metas = JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).optJSONArray("metas")
                ?: return@runCatching emptyList()
            (0 until metas.length()).mapNotNull { i ->
                metas.optJSONObject(i)?.optString("id")?.takeIf { it.matches(Regex("tt\\d+")) }
            }.distinct().take(20)
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(emptyList())
}

private fun posterUrl(imdbId: String) = "https://images.metahub.space/poster/medium/$imdbId/img"

@Composable
internal fun PinFilmStripBackdrop(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var ids by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(Unit) {
        ids = PinBackdropPosters.load(CleanStreamSettings.config(context).value.serverUrl)
    }
    if (ids.size < 6) return

    // Every strip has all the posters (wider than the screen, so there is never a gap),
    // each starting at a different one, so the three strips differ
    val strips = listOf(0, 1, 2).map { strip ->
        val start = (strip * ids.size) / 3
        ids.drop(start) + ids.take(start)
    }
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.42f },
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            strips.forEachIndexed { index, posters ->
                // The middle strip runs the other way, like film going back on the reel
                FilmStrip(posters = posters, reverse = index == 1)
            }
        }
        // Darkened towards the middle, where the code boxes and the dial are
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.45f)),
                    )
                )
        )
    }
}

@Composable
private fun FilmStrip(posters: List<String>, reverse: Boolean) {
    if (posters.isEmpty()) return
    val density = LocalDensity.current
    // One full set of posters; it is drawn twice so the strip loops without a seam
    val setWidthPx = with(density) { ((PosterWidth + PosterGap) * posters.size).toPx() }
    val progress by rememberInfiniteTransition(label = "pinFilmStrip").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = ROW_SECONDS * 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pinFilmStripOffset",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0B0B0B)),
    ) {
        Sprockets()
        Row(
            modifier = Modifier
                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                .graphicsLayer {
                    translationX = if (reverse) -setWidthPx + progress * setWidthPx else -progress * setWidthPx
                },
            horizontalArrangement = Arrangement.spacedBy(PosterGap),
        ) {
            (posters + posters + posters).forEach { id ->
                AsyncImage(
                    model = posterUrl(id),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(PosterWidth)
                        .height(PosterHeight)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF1A1A1A)),
                )
            }
        }
        Sprockets()
    }
}

/** The row of holes along a film's edge. */
@Composable
private fun Sprockets() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(SprocketBand)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(48) {
            Box(
                modifier = Modifier
                    .size(width = 8.dp, height = 6.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Color(0xFF3A3A3A)),
            )
        }
    }
}
