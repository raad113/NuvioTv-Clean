package com.nuvio.tv.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices
import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Kind
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.CleanStreamStarterAddons
import com.nuvio.tv.core.cleanstream.CleanText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * NuvioTv-Clean: "What should Nuvio Clean skip?" for one profile (the owner's request,
 * December 2026). Each kind is Skip or Allow (CleanStreamFilterChoices); asked in Create
 * Profile, once on Home for profiles made before, and in Settings > Nuvio Clean.
 */

private val Teal = Color(0xFF3FD0C9)
private val Mint = Color(0xFF7FE0C8)

internal fun kindName(kind: Kind): String = when (kind) {
    Kind.KISSING -> CleanText.t("Kissing", "التقبيل")
    Kind.SEX -> CleanText.t("Sex scenes", "المشاهد الجنسية")
    Kind.NUDITY -> CleanText.t("Nudity", "العري")
    Kind.VIOLENCE -> CleanText.t("Violence", "العنف")
    Kind.LANGUAGE -> CleanText.t("Strong language", "الألفاظ البذيئة")
    Kind.DRUGS -> CleanText.t("Drugs and alcohol", "المخدرات والكحول")
    Kind.FEAR -> CleanText.t("Frightening scenes", "المشاهد المخيفة")
}

private fun kindNote(kind: Kind): String = when (kind) {
    Kind.KISSING -> CleanText.t("Kisses and romantic moments", "القبلات واللحظات الرومانسية")
    Kind.SEX -> CleanText.t("Sexual scenes", "المشاهد ذات الطابع الجنسي")
    Kind.NUDITY -> CleanText.t("Bare bodies", "الأجساد المكشوفة")
    Kind.VIOLENCE -> CleanText.t("Strong fights, blood, killing", "العراك الشديد والدماء والقتل")
    Kind.LANGUAGE -> CleanText.t("Swear words are muted, the film goes on", "تُكتم الشتائم ويستمر الفيلم")
    Kind.DRUGS -> CleanText.t("Drug use and drinking", "تعاطي المخدرات والشرب")
    Kind.FEAR -> CleanText.t("Scenes that may scare children", "مشاهد قد تخيف الأطفال")
}

/** A short line of what is skipped, for the Create Profile button. */
fun filterSummary(skip: Set<Kind>): String {
    val skipped = Kind.entries.filter { it in skip }
    return when {
        skipped.isEmpty() -> CleanText.t("Nothing skipped", "لا يُتخطى شيء")
        skipped.size == Kind.entries.size -> CleanText.t("Everything", "كل شيء")
        else -> CleanText.t("Skips ${skipped.size} of ${Kind.entries.size}: ", "يتخطى ${skipped.size} من ${Kind.entries.size}: ") +
            skipped.joinToString(CleanText.t(", ", "، ")) { kindName(it) }
    }
}

/**
 * The dialog. [initial] is what is skipped now; Save gives the new choice, Back gives
 * [onDismiss] (nothing changes).
 */
@Composable
fun CleanStreamFilterDialog(
    title: String,
    initial: Set<Kind>,
    onSave: (Set<Kind>) -> Unit,
    onDismiss: () -> Unit,
) {
    var skip by remember { mutableStateOf(initial) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .heightIn(max = 620.dp)
                .background(Color(0xFF161C26), shape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 30.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, color = Color(0xFFEEF2F8), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(
                CleanText.t("Press OK to switch between Skip and Allow.", "اضغط OK للتبديل بين تخطٍّ وسماح."),
                color = Color(0xFFB4BFCE),
                fontSize = 14.sp,
            )
            Kind.entries.forEachIndexed { index, kind ->
                ChoiceRow(
                    kind = kind,
                    skipped = kind in skip,
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                ) { skip = CleanStreamFilterChoices.toggle(skip, kind) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                PillButton(CleanText.t("Save", "حفظ"), primary = true) { onSave(skip) }
                PillButton(CleanText.t("Cancel", "إلغاء"), primary = false, onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun ChoiceRow(kind: Kind, skipped: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (focused) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f), shape)
            .border(if (focused) 1.5.dp else 1.dp, if (focused) Color.White.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.08f), shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(kindName(kind), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(kindNote(kind), color = Color(0xFF8D99AB), fontSize = 12.sp)
        }
        Box(
            modifier = Modifier
                .width(110.dp)
                .background(if (skipped) Teal.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f), RoundedCornerShape(50))
                .border(1.dp, if (skipped) Teal else Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (skipped) {
                    if (kind == Kind.LANGUAGE) CleanText.t("✓ Mute", "✓ كتم") else CleanText.t("✓ Skip", "✓ تخطٍّ")
                } else CleanText.t("Allow", "سماح"),
                color = if (skipped) Mint else Color.White.copy(alpha = 0.75f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun PillButton(text: String, primary: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .background(
                when {
                    focused && primary -> Teal
                    focused -> Color.White.copy(alpha = 0.22f)
                    primary -> Teal.copy(alpha = 0.18f)
                    else -> Color.White.copy(alpha = 0.06f)
                },
                shape,
            )
            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.25f), shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (focused && primary) Color(0xFF0D1117) else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Save [skip] as [profileId]'s filter levels. */
fun saveFilterChoices(context: Context, profileId: Int, skip: Set<Kind>) {
    val current = CleanStreamSettings.levelKeysFor(context, profileId)
    CleanStreamSettings.setLevelsFor(
        context, profileId,
        CleanStreamFilterChoices.toLevels(skip, current, CleanStreamSettings.defaultLevelKeys),
    )
}

/** What [profileId] skips now. */
fun currentFilterChoices(context: Context, profileId: Int): Set<Kind> =
    CleanStreamFilterChoices.fromLevels(CleanStreamSettings.levelKeysFor(context, profileId))

/** True while the one-time question is on screen (other Home cards wait). */
object CleanStreamFilterQuestion {
    private val _showing = MutableStateFlow(false)
    val showing: StateFlow<Boolean> = _showing.asStateFlow()
    internal fun set(value: Boolean) { _showing.value = value }
}

/**
 * Once per profile, on Home: profiles made before "What to skip" was in Create Profile
 * are asked now. Cancel or Back keeps what they had and doesn't ask again.
 */
@Composable
fun CleanStreamFilterFirstRunQuestion(profileId: Int, profileName: String?) {
    val context = LocalContext.current
    val starterOffer by CleanStreamStarterAddons.offer.collectAsState()
    var asked by remember(profileId) {
        CleanStreamSettings.init(context)
        mutableStateOf(CleanStreamSettings.filtersAsked(profileId))
    }
    val show = !asked && starterOffer == null
    LaunchedEffect(show) { CleanStreamFilterQuestion.set(show) }
    if (!show) return
    val initial = remember(profileId) { currentFilterChoices(context, profileId) }
    CleanStreamFilterDialog(
        title = if (profileName.isNullOrBlank()) CleanText.t("What should Nuvio Clean skip on this profile?", "ما الذي يتخطاه نوفيو كلين في هذا الملف؟")
        else CleanText.t("What should Nuvio Clean skip for $profileName?", "ما الذي يتخطاه نوفيو كلين لـ $profileName؟"),
        initial = initial,
        onSave = { skip ->
            saveFilterChoices(context, profileId, skip)
            asked = true
        },
        onDismiss = {
            CleanStreamSettings.setFiltersAsked(profileId)
            asked = true
        },
    )
}
