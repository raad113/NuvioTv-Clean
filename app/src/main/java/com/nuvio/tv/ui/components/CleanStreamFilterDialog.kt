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
import com.nuvio.tv.ui.components.TouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices
import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Kind
import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Mode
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

fun kindName(kind: Kind): String = when (kind) {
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

/** The value shown for a kind: Skip, Ask, Off (strong language: Mute, Off). */
fun modeLabel(kind: Kind, mode: Mode): String = when {
    mode == Mode.ALLOW -> CleanText.t("Off", "إيقاف")
    kind == Kind.LANGUAGE -> CleanText.t("Mute", "كتم")
    mode == Mode.ASK -> CleanText.t("Ask", "اسأل")
    else -> CleanText.t("Skip", "تخطٍّ")
}

/** A short line of the choices, for the Create Profile button and the Settings row. */
fun filterSummary(modes: Map<Kind, Mode>): String {
    val skip = Kind.entries.filter { modes[it] == Mode.SKIP }
    val ask = Kind.entries.filter { modes[it] == Mode.ASK }
    if (skip.isEmpty() && ask.isEmpty()) return CleanText.t("Nothing skipped", "لا يُتخطى شيء")
    val sep = CleanText.t(", ", "، ")
    return listOfNotNull(
        skip.takeIf { it.isNotEmpty() }?.let { CleanText.t("Skip: ", "تخطٍّ: ") + it.joinToString(sep) { k -> kindName(k) } },
        ask.takeIf { it.isNotEmpty() }?.let { CleanText.t("Ask: ", "اسأل: ") + it.joinToString(sep) { k -> kindName(k) } },
    ).joinToString(" · ")
}

/**
 * The dialog. [initial] is what is skipped now; Save gives the new choice, Back gives
 * [onDismiss] (nothing changes).
 */
@Composable
fun CleanStreamFilterDialog(
    title: String,
    initial: Map<Kind, Mode>,
    onSave: (Map<Kind, Mode>) -> Unit,
    onDismiss: () -> Unit,
) {
    var modes by remember { mutableStateOf(initial) }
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
                CleanText.t(
                    "Press OK to change. Skip: skipped by itself. Ask: a card asks \"Skip?\" when it starts. Allow: plays.",
                    "اضغط OK للتغيير. تخطٍّ: يُتخطى تلقائياً. اسأل: تسأل بطاقة \"تخطي؟\" عند بدايته. سماح: يُعرض.",
                ),
                color = Color(0xFFB4BFCE),
                fontSize = 14.sp,
            )
            Kind.entries.forEachIndexed { index, kind ->
                ChoiceRow(
                    kind = kind,
                    mode = modes[kind] ?: Mode.ALLOW,
                    modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                ) { modes = CleanStreamFilterChoices.next(modes, kind) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                PillButton(CleanText.t("Save", "حفظ"), primary = true) { onSave(modes) }
                PillButton(CleanText.t("Cancel", "إلغاء"), primary = false, onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun ChoiceRow(kind: Kind, mode: Mode, modifier: Modifier, onClick: () -> Unit) {
    val skipped = mode != Mode.ALLOW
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
                .width(120.dp)
                .background(if (skipped) Teal.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f), RoundedCornerShape(50))
                .border(1.dp, if (skipped) Teal else Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                when {
                    mode == Mode.ALLOW -> CleanText.t("Allow", "سماح")
                    kind == Kind.LANGUAGE -> CleanText.t("✓ Mute", "✓ كتم")
                    mode == Mode.ASK -> CleanText.t("? Ask", "؟ اسأل")
                    else -> CleanText.t("✓ Skip", "✓ تخطٍّ")
                },
                color = if (skipped) Mint else Color.White.copy(alpha = 0.75f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun PillButton(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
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

/** Save [modes] as [profileId]'s filter levels and the kinds its scene card asks about. */
fun saveFilterChoices(context: Context, profileId: Int, modes: Map<Kind, Mode>) {
    val current = CleanStreamSettings.levelKeysFor(context, profileId)
    CleanStreamSettings.setAskKindsFor(context, profileId, CleanStreamFilterChoices.askKinds(modes))
    CleanStreamSettings.setLevelsFor(
        context, profileId,
        CleanStreamFilterChoices.toLevels(modes, current, CleanStreamSettings.defaultLevelKeys),
    )
}

/** What [profileId] does now with each kind. */
fun currentFilterChoices(context: Context, profileId: Int): Map<Kind, Mode> =
    CleanStreamFilterChoices.fromSettings(
        CleanStreamSettings.levelKeysFor(context, profileId),
        CleanStreamSettings.askKindsFor(context, profileId),
    )

/**
 * Once per profile, on Home: profiles made before "What to skip" was in Create Profile
 * are asked now. Cancel keeps what they had and doesn't ask again. On a children's
 * profile a grown-up enters the main profile's PIN first (when it has one); "Later"
 * asks again at the next start of the app.
 */
@Composable
fun CleanStreamFilterFirstRunQuestion(profileId: Int, profileName: String?) {
    val context = LocalContext.current
    val starterOffer by CleanStreamStarterAddons.offer.collectAsState()
    var asked by remember(profileId) {
        CleanStreamSettings.init(context)
        mutableStateOf(CleanStreamSettings.filtersAsked(profileId) || profileId in CleanStreamFilterQuestion.laterThisRun)
    }
    val show = !asked && starterOffer == null
    LaunchedEffect(show) { CleanStreamFilterQuestion.set(show) }
    if (!show) return
    // null while checking whether a grown-up's PIN is needed
    var needsPin by remember(profileId) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(profileId) {
        needsPin = com.nuvio.tv.ui.screens.profile.cleanStreamNeedsParentPin(context, profileId)
    }
    var stage by remember(profileId) { mutableStateOf("intro") }
    val later = {
        CleanStreamFilterQuestion.laterThisRun += profileId
        asked = true
    }
    when {
        needsPin == null -> return
        needsPin == true && stage == "intro" -> ParentIntro(
            profileName = profileName,
            onEnterPin = { stage = "pin" },
            onLater = later,
        )
        needsPin == true && stage == "pin" -> com.nuvio.tv.ui.screens.profile.CleanStreamParentPinGate(
            onUnlocked = { stage = "choose" },
            onCancel = later,
        )
        else -> {
            val initial = remember(profileId) { currentFilterChoices(context, profileId) }
            CleanStreamFilterDialog(
                title = if (profileName.isNullOrBlank()) CleanText.t("What should Nuvio Clean skip on this profile?", "ما الذي يتخطاه نوفيو كلين في هذا الملف؟")
                else CleanText.t("What should Nuvio Clean skip for $profileName?", "ما الذي يتخطاه نوفيو كلين لـ $profileName؟"),
                initial = initial,
                onSave = { modes ->
                    saveFilterChoices(context, profileId, modes)
                    asked = true
                },
                onDismiss = {
                    CleanStreamSettings.setFiltersAsked(profileId)
                    asked = true
                },
            )
        }
    }
}

/** "A grown-up needs to choose": before the main profile's PIN on a children's profile. */
@Composable
private fun ParentIntro(profileName: String?, onEnterPin: () -> Unit, onLater: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Dialog(onDismissRequest = onLater, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .background(Color(0xFF161C26), shape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
                .padding(horizontal = 30.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                CleanText.t("New: choose what to skip", "جديد: اختر ما يُتخطى"),
                color = Color(0xFFEEF2F8), fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                if (profileName.isNullOrBlank()) CleanText.t(
                    "A parent can now choose what Nuvio Clean skips on this profile: kissing, nudity, violence and more. Enter the main profile's PIN to choose.",
                    "يمكن للوالدين الآن اختيار ما يتخطاه نوفيو كلين في هذا الملف: التقبيل والعري والعنف وغيرها. أدخل رمز الملف الرئيسي للاختيار.",
                ) else CleanText.t(
                    "A parent can now choose what Nuvio Clean skips for $profileName: kissing, nudity, violence and more. Enter the main profile's PIN to choose.",
                    "يمكن للوالدين الآن اختيار ما يتخطاه نوفيو كلين لـ $profileName: التقبيل والعري والعنف وغيرها. أدخل رمز الملف الرئيسي للاختيار.",
                ),
                color = Color(0xFFB4BFCE), fontSize = 15.sp, lineHeight = 21.sp,
            )
            Text(
                CleanText.t("Until then, everything stays as it is.", "حتى ذلك الحين يبقى كل شيء كما هو."),
                color = Color(0xFF8D99AB), fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(CleanText.t("Enter PIN", "إدخال الرمز"), primary = true, modifier = Modifier.focusRequester(focus), onClick = onEnterPin)
                PillButton(CleanText.t("Later", "لاحقاً"), primary = false, onClick = onLater)
            }
        }
    }
}

/** True while the one-time question is on screen (other Home cards wait). */
object CleanStreamFilterQuestion {
    private val _showing = MutableStateFlow(false)
    val showing: StateFlow<Boolean> = _showing.asStateFlow()
    internal fun set(value: Boolean) { _showing.value = value }
    /** Profiles whose grown-up chose "Later": asked again at the next start of the app. */
    internal val laterThisRun = mutableSetOf<Int>()
}
