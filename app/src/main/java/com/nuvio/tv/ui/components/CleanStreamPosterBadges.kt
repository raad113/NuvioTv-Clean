package com.nuvio.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Shield as OutlinedShield
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamBadges
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import kotlinx.coroutines.launch

// Same look as the pale "#17 Today" tabs that catalog posters carry at the top
private val TabBackground = Color(0xFFD3F0F6)
private val TabText = Color(0xFF17485A)
private val ShieldBackground = Color(0xCC101820)
private val ShieldConfirmed = Color(0xFF78ECC8) // the mint of the Nuvio Clean logo
private val ShieldUnconfirmed = Color(0xB3FFFFFF)

/** How far the tab reaches up onto the poster; the rest hangs below it. */
private val TabOverlap = 8.dp

/**
 * NuvioTv-Clean: a small tab sitting on a poster's bottom border, like the
 * "#17 Today" tabs on the top border, for titles that are not out yet:
 * "Digital in 5 days", "Out tomorrow", "Premieres in 3 days", "S2E5 today",
 * "In cinemas". Place it right after the poster card in the card's column.
 * It takes no space itself, so rows keep their height, and only its upper
 * half lies on the picture, clear of the title art.
 */
@Composable
fun CleanStreamPosterTab(item: MetaPreview, modifier: Modifier = Modifier) {
    val badge = rememberCleanBadge(item) ?: return
    val text = CleanStreamBadges.upcomingText(badge) ?: return
    Box(modifier = modifier.fillMaxWidth().height(0.dp).zIndex(3f)) {
        Text(
            text = text,
            color = TabText,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .offset(y = -TabOverlap)
                .background(TabBackground, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/**
 * NuvioTv-Clean: a small shield for the corner of a poster. Solid mint when
 * the title has confirmed skips, a faded outline when it only has unconfirmed
 * ones, nothing otherwise.
 */
@Composable
fun CleanStreamPosterShield(item: MetaPreview, modifier: Modifier = Modifier) {
    val badge = rememberCleanBadge(item) ?: return
    if (!badge.clean && !badge.hasUnconfirmed) return
    Box(
        modifier = modifier.size(16.dp).background(ShieldBackground, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (badge.clean) Icons.Filled.Shield else Icons.Outlined.OutlinedShield,
            contentDescription = if (badge.clean) "Clean version available" else "Unconfirmed skips available",
            tint = if (badge.clean) ShieldConfirmed else ShieldUnconfirmed,
            modifier = Modifier.size(10.dp),
        )
    }
}

/** This poster's tags from the server, or null when none apply or they are not loaded yet. */
@Composable
private fun rememberCleanBadge(item: MetaPreview): CleanStreamBadges.Badge? {
    val config by CleanStreamSettings.flow.collectAsState()
    if (!config.enabled) return null
    val serverHost = config.serverUrl.substringAfter("://").substringBefore('/')
    if (serverHost.isNotBlank() && item.poster?.contains(serverHost) == true) return null
    val key = badgeKeyFor(item) ?: return null
    LaunchedEffect(key) { CleanStreamBadges.request(key, isShow = item.type != ContentType.MOVIE) }
    // Only this poster's tag is followed: reading the whole map redrew every poster on
    // screen each time tags arrived for others, which happens all the time while scrolling
    val badges = CleanStreamBadges.badges.collectAsState()
    val badge by androidx.compose.runtime.remember(key) {
        androidx.compose.runtime.derivedStateOf { badges.value[key] }
    }
    return badge
}

private val ImdbIdPattern = Regex("tt\\d+")
private val TmdbIdPattern = Regex("^tmdb:(\\d+)")

/**
 * The id the server knows the title by: its IMDb id, or for catalogs that
 * use TMDB numbers (ids like "tmdb:603"), tmdb:movie:603 / tmdb:tv:603.
 */
internal fun badgeKeyFor(item: MetaPreview): String? {
    listOfNotNull(item.imdbId, item.id)
        .map { it.substringBefore(':') }
        .firstOrNull { it.matches(ImdbIdPattern) }
        ?.let { return it }
    val tmdb = TmdbIdPattern.find(item.id)?.groupValues?.get(1) ?: return null
    val kind = if (item.type == ContentType.MOVIE) "movie" else "tv"
    return "tmdb:$kind:$tmdb"
}

/* ------------------------------------------------------------------ */
/* Trusted editors: confirm or unconfirm a whole film from its poster  */
/* ------------------------------------------------------------------ */

/** Outlives the poster menu, which closes as soon as an action is chosen. */
private val editorScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

/**
 * Extra poster-menu actions (hold OK on a poster) for trusted editors: "confirm
 * all scenes" when the film has unconfirmed ones, "mark scenes unconfirmed" when
 * it has confirmed ones. Nothing for viewers without an editor key, for shows,
 * or for films without skips.
 */
@Composable
fun cleanStreamEditorPosterActions(item: MetaPreview, onDone: () -> Unit): List<Pair<String, () -> Unit>> {
    val config by CleanStreamSettings.flow.collectAsState()
    if (!config.enabled || config.editorKey.isBlank()) return emptyList()
    // Choosing another poster or backdrop for everyone, for films and shows alike
    val artworkActions = cleanStreamArtworkActions(item, onDone)
    if (item.type != ContentType.MOVIE) return artworkActions
    return artworkActions + cleanStreamSceneActions(item, config, onDone)
}

/**
 * NuvioTv-Clean: for trusted editors, "change poster" and "change background" (and
 * "original pictures" once changed) on any film or show: opens the picker
 * (CleanStreamArtworkPicker), whose choice everyone sees.
 */
@Composable
private fun cleanStreamArtworkActions(item: MetaPreview, onDone: () -> Unit): List<Pair<String, () -> Unit>> {
    val id = (item.imdbId ?: item.id).takeIf { it.startsWith("tt") } ?: return emptyList()
    val chosen by com.nuvio.tv.core.cleanstream.CleanStreamArtwork.chosen.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val t = com.nuvio.tv.core.cleanstream.CleanText::t
    fun open(kind: com.nuvio.tv.core.cleanstream.ArtworkKind) {
        com.nuvio.tv.core.cleanstream.CleanStreamArtwork.openPicker(
            com.nuvio.tv.core.cleanstream.ArtworkPickerRequest(contentId = id, title = item.name, kind = kind)
        )
        onDone()
    }
    val hiddenForChildren = com.nuvio.tv.core.cleanstream.CleanStreamChildrenFilter.isNotForChildren(id)
    fun setChildren(hide: Boolean) {
        editorScope.launch {
            val ok = com.nuvio.tv.core.cleanstream.CleanStreamChildrenFilter.setChoice(context, id, hide)
            android.widget.Toast.makeText(
                context,
                when {
                    !ok -> t("Could not save. Check the connection and your editor key.", "تعذر الحفظ. تحقق من الاتصال ومفتاح المحرر.")
                    hide -> t("Hidden from children's profiles", "مخفي عن ملفات الأطفال")
                    else -> t("Shown on children's profiles", "ظاهر في ملفات الأطفال")
                },
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
        onDone()
    }
    // Films still being marked stay out of the rows until the editor finishes them
    LaunchedEffect(id) { com.nuvio.tv.core.cleanstream.CleanStreamEditing.refresh(context) }
    val stillMarkingIds by com.nuvio.tv.core.cleanstream.CleanStreamEditing.ids.collectAsState()
    val stillMarking = id.substringBefore(':') in stillMarkingIds
    fun setMarking(still: Boolean) {
        editorScope.launch {
            val ok = com.nuvio.tv.core.cleanstream.CleanStreamEditing.set(context, id, still)
            android.widget.Toast.makeText(
                context,
                when {
                    !ok -> t("Could not save. Check the connection and your editor key.", "تعذر الحفظ. تحقق من الاتصال ومفتاح المحرر.")
                    still -> t("Kept out of the rows until you finish marking", "مخفي من القوائم حتى تنتهي من التحديد")
                    else -> t("Finished: it now appears in the Nuvio Clean rows", "تم: يظهر الآن في قوائم نوفيو كلين")
                },
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
        onDone()
    }
    val blockedIds by com.nuvio.tv.core.cleanstream.CleanStreamEditing.blocked.collectAsState()
    val blocked = id.substringBefore(':') in blockedIds
    fun setBlocked(hide: Boolean) {
        editorScope.launch {
            val ok = com.nuvio.tv.core.cleanstream.CleanStreamEditing.setBlocked(context, id, hide)
            android.widget.Toast.makeText(
                context,
                when {
                    !ok -> t("Could not save. Check the connection and your editor key.", "تعذر الحفظ. تحقق من الاتصال ومفتاح المحرر.")
                    hide -> t("Hidden from all Nuvio Clean rows (for everyone)", "مخفي من كل قوائم نوفيو كلين (للجميع)")
                    else -> t("Back in the Nuvio Clean rows", "عاد إلى قوائم نوفيو كلين")
                },
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
        onDone()
    }
    return buildList {
        if (blocked) {
            add(t("Nuvio Clean: show in the rows again (for everyone)", "نوفيو كلين: إظهار في القوائم مجدداً (للجميع)") to { setBlocked(false) })
        } else {
            add(t("Nuvio Clean: hide from all rows (for everyone)", "نوفيو كلين: إخفاء من كل القوائم (للجميع)") to { setBlocked(true) })
        }
        if (stillMarking) {
            add(t("Nuvio Clean: finished marking (show in rows)", "نوفيو كلين: انتهيت من التحديد (إظهار في القوائم)") to { setMarking(false) })
        } else {
            add(t("Nuvio Clean: still marking (hide from rows)", "نوفيو كلين: ما زلت أحدد (إخفاء من القوائم)") to { setMarking(true) })
        }
        // Whether children's profiles see this title in the Nuvio Clean rows (for everyone)
        if (hiddenForChildren) {
            add(t("Nuvio Clean: fine for children (for everyone)", "نوفيو كلين: مناسب للأطفال (للجميع)") to { setChildren(false) })
        } else {
            add(t("Nuvio Clean: not for children (for everyone)", "نوفيو كلين: غير مناسب للأطفال (للجميع)") to { setChildren(true) })
        }
        add(t("Nuvio Clean: change poster (for everyone)", "نوفيو كلين: تغيير الملصق (للجميع)") to { open(com.nuvio.tv.core.cleanstream.ArtworkKind.POSTER) })
        add(t("Nuvio Clean: change background (for everyone)", "نوفيو كلين: تغيير الخلفية (للجميع)") to { open(com.nuvio.tv.core.cleanstream.ArtworkKind.BACKGROUND) })
        if (chosen[id.substringBefore(':')] != null) {
            add(t("Nuvio Clean: original pictures", "نوفيو كلين: الصور الأصلية") to {
                editorScope.launch {
                    val ok = com.nuvio.tv.core.cleanstream.CleanStreamArtwork.choose(context, id, com.nuvio.tv.core.cleanstream.ArtworkKind.POSTER, null) &&
                        com.nuvio.tv.core.cleanstream.CleanStreamArtwork.choose(context, id, com.nuvio.tv.core.cleanstream.ArtworkKind.BACKGROUND, null)
                    android.widget.Toast.makeText(
                        context,
                        if (ok) t("The original pictures are back for everyone", "عادت الصور الأصلية للجميع")
                        else t("Could not change the pictures. Check the connection and your editor key.", "تعذر تغيير الصور. تحقق من الاتصال ومفتاح المحرر."),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
                onDone()
            })
        }
    }
}

/** "Confirm all scenes" / "mark scenes unconfirmed" for a film (editors). */
@Composable
private fun cleanStreamSceneActions(
    item: MetaPreview,
    config: com.nuvio.tv.core.cleanstream.CleanStreamConfig,
    onDone: () -> Unit,
): List<Pair<String, () -> Unit>> {
    val key = badgeKeyFor(item)?.takeIf { it.startsWith("tt") } ?: return emptyList()
    // Also for posters from the Nuvio Clean rows (their tags are drawn into the image)
    LaunchedEffect(key) { CleanStreamBadges.request(key) }
    val badges by CleanStreamBadges.badges.collectAsState()
    val badge = badges[key] ?: return emptyList()
    if (!badge.clean && !badge.hasUnconfirmed) return emptyList()
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val t = com.nuvio.tv.core.cleanstream.CleanText::t
    fun run(confirm: Boolean) {
        val serverUrl = config.serverUrl
        editorScope.launch {
            val changed = com.nuvio.tv.core.cleanstream.CleanStreamClient.editorSetTitle(serverUrl, key, confirm)
            CleanStreamBadges.refresh(key)
            if (changed != null) com.nuvio.tv.core.cleanstream.CleanStreamRowsRefresh.request()
            val text = when {
                changed == null -> t("Could not change the scenes. Check the connection and your editor key.", "تعذر تغيير المشاهد. تحقق من الاتصال ومفتاح المحرر.")
                confirm -> t("$changed scene(s) confirmed for everyone", "تم تأكيد $changed مشهد للجميع")
                else -> t("$changed scene(s) are unconfirmed again", "أصبح $changed مشهد غير مؤكد")
            }
            android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
        }
        onDone()
    }
    return buildList {
        if (badge.hasUnconfirmed) add(t("Nuvio Clean: confirm all scenes", "نوفيو كلين: تأكيد كل المشاهد") to { run(true) })
        if (badge.clean) add(t("Nuvio Clean: mark scenes unconfirmed", "نوفيو كلين: إلغاء تأكيد المشاهد") to { run(false) })
    }
}
