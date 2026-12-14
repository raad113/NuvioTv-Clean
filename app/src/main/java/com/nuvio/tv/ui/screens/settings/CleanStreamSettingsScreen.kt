@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import kotlinx.coroutines.launch

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamCategory
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.CleanStreamTiming
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * NuvioTv-Clean settings: turn automatic skipping on or off, choose the
 * CleanStream server, and set how strict each filter is.
 * Changes apply to the next title you play.
 */
@Composable
fun CleanStreamSettingsContent(
    initialFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val config by remember { CleanStreamSettings.config(context) }.collectAsStateWithLifecycle()
    val languageContext = androidx.compose.ui.platform.LocalContext.current
    var showServerDialog by remember { mutableStateOf(false) }
    var showEditorDialog by remember { mutableStateOf(false) }
    var showWordsDialog by remember { mutableStateOf(false) }
    // NuvioTv-Clean: "What to skip" for the open profile
    var showSkipChoices by remember { mutableStateOf(false) }
    // On a children's profile, changes to what is skipped wait for the main profile's PIN
    // (when it has one); once entered, it isn't asked again while this screen is open
    var parentUnlocked by remember { mutableStateOf(false) }
    var parentPinFor by remember { mutableStateOf<(() -> Unit)?>(null) }
    val gateScope = androidx.compose.runtime.rememberCoroutineScope()
    val withParentPin: (() -> Unit) -> Unit = { action ->
        if (parentUnlocked) action()
        else gateScope.launch {
            if (com.nuvio.tv.ui.screens.profile.cleanStreamNeedsParentPin(context, CleanStreamSettings.currentProfileId)) parentPinFor = action
            else action()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsDetailHeader(
            title = "Nuvio Clean",
            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("Skip or mute unwanted scenes using CleanStream community data", "تخطي المشاهد غير المرغوبة وكتم الألفاظ ببيانات مجتمع كلين ستريم")
        )

        SettingsGroupCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val listState = rememberLazyListState()
            SettingsSearchAutoScroll(listState) // NuvioTv-Clean: settings search
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = NuvioTheme.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "cleanstream_enabled") {
                        SettingsToggleRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Scene skipping", "تخطي المشاهد"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("Skip flagged scenes and mute flagged language while playing", "تخطي المشاهد المحددة وكتم الألفاظ أثناء التشغيل"),
                            checked = config.enabled,
                            onToggle = { withParentPin { CleanStreamSettings.setEnabled(!config.enabled) } },
                            modifier = Modifier
                                .padding(top = NuvioTheme.spacing.xxs)
                                .then(
                                    if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester)
                                    else Modifier
                                )
                        )
                    }
                    item(key = "cleanstream_head_skip") {
                        SettingsSectionLabel(text = com.nuvio.tv.core.cleanstream.CleanText.t("What to skip · this profile", "ما يُتخطى · هذا الملف"))
                    }
                    // NuvioTv-Clean: what this profile skips, one row per kind: Skip (by
                    // itself), Ask (the scene card) or Off; strong language Mute or Off
                    // (the owner's choice; Off/Low/Medium/High before)
                    val skipNow = com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.fromSettings(
                        config.levels.entries.associate { (cat, level) -> cat.key to level.key },
                        config.askKinds,
                    )
                    com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Kind.entries.forEach { kind ->
                        item(key = "cleanstream_kind_${kind.name}") {
                            val mode = skipNow[kind] ?: com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Mode.ALLOW
                            SettingsActionRow(
                                title = com.nuvio.tv.ui.components.kindName(kind),
                                subtitle = if (kind.canAsk) com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "This profile. Press to change: Skip, Ask, Off",
                                    "هذا الملف. اضغط للتغيير: تخطٍّ، اسأل، إيقاف",
                                ) else com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "This profile. Press to change: Mute, Off",
                                    "هذا الملف. اضغط للتغيير: كتم، إيقاف",
                                ),
                                value = com.nuvio.tv.ui.components.modeLabel(kind, mode),
                                onClick = {
                                    withParentPin {
                                        com.nuvio.tv.ui.components.saveFilterChoices(
                                            context,
                                            CleanStreamSettings.currentProfileId,
                                            com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.next(skipNow, kind),
                                        )
                                    }
                                },
                                enabled = config.enabled,
                                modifier = Modifier
                            )
                        }
                    }
                    // NuvioTv-Clean: who the profile is for. It no longer decides what is
                    // skipped ("What to skip" above does); it turns the children's
                    // protections on or off
                    item(key = "cleanstream_skip_mode") {
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Who is this profile for?", "لمن هذا الملف؟"),
                            subtitle = if (config.skipWithButton) {
                                com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "Adults: all films show in the Nuvio Clean rows, and a film plays even if the skip list can't be loaded",
                                    "البالغون: تظهر كل الأفلام في صفوف نوفيو كلين، ويُعرض الفيلم حتى لو تعذر تحميل قائمة التخطي",
                                )
                            } else {
                                com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "Family: adult films are left out of the Nuvio Clean rows, the film pauses if the skip list can't be loaded, and changes here need the main profile's PIN",
                                    "العائلة: تُستبعد أفلام الكبار من صفوف نوفيو كلين، ويتوقف الفيلم إن تعذر تحميل قائمة التخطي، والتغييرات هنا تحتاج رمز الملف الرئيسي",
                                )
                            },
                            value = if (config.skipWithButton) com.nuvio.tv.core.cleanstream.CleanText.t("Adults", "البالغون")
                            else com.nuvio.tv.core.cleanstream.CleanText.t("Family", "العائلة"),
                            onClick = { withParentPin { CleanStreamSettings.setSkipWithButton(!config.skipWithButton) } },
                            enabled = config.enabled,
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_subtitle_mute") {
                        SettingsToggleRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Mute bad language using subtitles", "كتم الألفاظ السيئة باستخدام الترجمة"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("Mutes the sound while subtitle lines with strong English or Arabic swear words are spoken. Uses subtitles from your subtitle add-ons", "يكتم الصوت أثناء الجمل التي فيها شتائم قوية بالإنجليزية أو العربية. يستخدم الترجمات من إضافات الترجمة"),
                            checked = config.subtitleMuteEnabled,
                            onToggle = { withParentPin { CleanStreamSettings.setSubtitleMuteEnabled(!config.subtitleMuteEnabled) } },
                            enabled = config.enabled,
                            modifier = Modifier
                        )
                    }
                    // AI scenes read ahead of playback (whole TV): nudity blurred, kissing/sex skipped or asked
                    item(key = "cleanstream_ai_scenes") {
                        SettingsToggleRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "Find scenes with AI (test)",
                                "إيجاد المشاهد بالذكاء الاصطناعي (تجريبي)",
                            ),
                            subtitle = (
                                // This TV couldn't prove it runs the genuine app: the server won't give it the model
                                if (com.nuvio.tv.core.cleanstream.CleanStreamDeviceProof.notProven &&
                                    !com.nuvio.tv.core.cleanstream.CleanStreamSceneModel.looksDownloaded(context)
                                ) com.nuvio.tv.core.cleanstream.CleanText.t("Not available on this TV. ", "غير متاح على هذا التلفاز. ") else ""
                            ) + com.nuvio.tv.core.cleanstream.CleanText.t(
                                "For films nobody has marked yet. The TV looks a minute ahead in the film and hides the scenes it finds (see the next row for adults' profiles). Downloads a 39 MB model once. No pictures leave the TV",
                                "للأفلام التي لم يحدد أحد مشاهدها بعد. ينظر التلفاز دقيقة إلى الأمام في الفيلم ويخفي المشاهد التي يجدها (انظر الصف التالي لملفات الكبار). يُنزَّل نموذج بحجم 39 ميغابايت مرة واحدة. لا تغادر أي صورة التلفاز",
                            ),
                            checked = config.aiScenesEnabled,
                            // Turning it off weakens protection: a children's profile needs the parent PIN
                            onToggle = {
                                if (config.aiScenesEnabled) withParentPin { CleanStreamSettings.setAiScenesEnabled(false) }
                                else CleanStreamSettings.setAiScenesEnabled(true)
                            },
                            enabled = config.enabled,
                            modifier = Modifier
                        )
                    }
                    // AI scenes on adults' profiles: blurred (test mode) or following What to skip.
                    // Shown on every TV: scenes other TVs' AI found reach this TV even with its AI off
                    item(key = "cleanstream_ai_blur_all") {
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "AI scenes on adults' profiles",
                                "مشاهد الذكاء الاصطناعي في ملفات الكبار",
                            ),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "For scenes this TV's AI finds and scenes other TVs' AI found. Blur them (test mode): every AI scene is blurred. Follow What to skip: skipped, asked with the scene card, or blurred, as each kind is set. Children's profiles always skip or blur",
                                "للمشاهد التي يجدها الذكاء الاصطناعي في هذا التلفاز أو في أجهزة أخرى. تمويهها (وضع الاختبار): يُموَّه كل مشهد يجده الذكاء الاصطناعي. اتباع «ما يُتخطى»: تُتخطى أو تسأل بطاقة المشهد أو تُموَّه حسب إعداد كل نوع. ملفات الأطفال تتخطى أو تموّه دائماً",
                            ),
                            value = if (config.aiBlurAll) com.nuvio.tv.core.cleanstream.CleanText.t("Blur them (test mode)", "تمويهها (وضع الاختبار)")
                            else com.nuvio.tv.core.cleanstream.CleanText.t("Follow What to skip", "اتباع «ما يُتخطى»"),
                            onClick = { CleanStreamSettings.setAiBlurAll(!config.aiBlurAll) },
                            enabled = config.enabled,
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_subtitle_words") {
                        val count = config.customMuteWords.split(',', '،').count { it.isNotBlank() }
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Extra words to mute", "كلمات إضافية للكتم"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("Your own words, separated by commas", "كلماتك الخاصة، تفصل بينها فواصل"),
                            value = if (count == 0) com.nuvio.tv.core.cleanstream.CleanText.t("None", "لا شيء") else com.nuvio.tv.core.cleanstream.CleanText.t("$count word${if (count == 1) "" else "s"}", "$count كلمة"),
                            onClick = { showWordsDialog = true },
                            enabled = config.enabled && config.subtitleMuteEnabled,
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_margin") {
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Safety margin", "هامش الأمان"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("Also skip this much before and after each scene, in case your copy is timed a little differently", "يُتخطى أيضاً هذا القدر قبل كل مشهد وبعده، في حال اختلف توقيت نسختك قليلاً"),
                            value = CleanStreamTiming.label(config.marginMs).removePrefix("+"),
                            onClick = { CleanStreamSettings.setMargin(CleanStreamTiming.nextAfter(CleanStreamTiming.MARGINS_MS, config.marginMs)) },
                            enabled = config.enabled,
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_offset") {
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Timing adjustment", "ضبط التوقيت"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("If skips happen too early, choose a + value; if too late, a - value. Set it back to 0 s for other titles", "إذا جاء التخطي مبكراً اختر قيمة +، وإذا تأخر اختر قيمة -. أعدها إلى 0 ث للعناوين الأخرى"),
                            value = CleanStreamTiming.label(config.offsetMs),
                            onClick = { CleanStreamSettings.setOffset(CleanStreamTiming.nextAfter(CleanStreamTiming.OFFSETS_MS, config.offsetMs)) },
                            enabled = config.enabled,
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_head_look") {
                        SettingsSectionLabel(text = com.nuvio.tv.core.cleanstream.CleanText.t("Language, sound and Home", "اللغة والصوت والرئيسية"))
                    }
                    item(key = "cleanstream_language") {
                        SettingsActionRow(
                            title = "App language / لغة التطبيق",
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "English or Arabic for the whole app: menus, settings, rows, film information and Nuvio Clean's messages",
                                "الإنجليزية أو العربية للتطبيق كله: القوائم والإعدادات والصفوف ومعلومات الأفلام ورسائل نوفيو كلين",
                            ),
                            value = if (config.arabic) "العربية" else "English",
                            onClick = { com.nuvio.tv.ui.components.chooseLanguage(languageContext, !config.arabic) },
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_opening_intro") {
                        SettingsToggleRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Opening animation", "حركة الافتتاح"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "The Nuvio Clean logo and sound each time the app opens or you come back to it. Any button skips it",
                                "شعار نوفيو كلين وصوته في كل مرة يُفتح فيها التطبيق أو تعود إليه. أي زر يتخطاه",
                            ),
                            checked = config.openingIntro,
                            onToggle = {
                                val on = !config.openingIntro
                                CleanStreamSettings.setOpeningIntro(on)
                                // Turned on: show it straight away
                                if (on) com.nuvio.tv.core.cleanstream.CleanStreamOpening.preview()
                            },
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_welcome_sound") {
                        val sound = com.nuvio.tv.core.cleanstream.CleanStreamWelcomeSound
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Opening sound", "صوت الافتتاح"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "Plays with the opening animation. Press to change it (you hear it straight away)",
                                "يُعزف مع حركة الافتتاح. اضغط لتغييره (تسمعه مباشرة)",
                            ),
                            value = sound.label(config.welcomeSoundStyle),
                            onClick = {
                                val next = sound.next(config.welcomeSoundStyle)
                                CleanStreamSettings.setWelcomeSoundStyle(next)
                                sound.play(languageContext, next)
                            },
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_rows_first") {
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Nuvio Clean rows first on Home", "صفوف نوفيو كلين أولاً في الرئيسية"),
                            subtitle = if (config.cleanRowsFirst) {
                                com.nuvio.tv.core.cleanstream.CleanText.t("The Nuvio Clean rows and collections come first on Home, until you arrange the rows yourself in Catalog reorder. New Nuvio Clean rows go next to the others", "تأتي صفوف ومجموعات نوفيو كلين أولاً في الرئيسية، حتى ترتّب الصفوف بنفسك. توضع صفوف نوفيو كلين الجديدة بجانب الأخرى")
                            } else {
                                com.nuvio.tv.core.cleanstream.CleanText.t("Home uses your own row order. Turn on to put the Nuvio Clean rows and collections first", "تستخدم الرئيسية ترتيبك للصفوف. فعّله لوضع صفوف نوفيو كلين أولاً")
                            },
                            value = if (config.cleanRowsFirst) com.nuvio.tv.core.cleanstream.CleanText.t("On", "مفعّل") else com.nuvio.tv.core.cleanstream.CleanText.t("Off", "متوقف"),
                            onClick = { CleanStreamSettings.setCleanRowsFirst(!config.cleanRowsFirst) },
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_library_row") {
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("My Library row on Home (this profile)", "صف مكتبتي في الرئيسية (هذا الملف)"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t(
                                "Shows the films and shows you saved to your Library as a row on Home, newest first, next to the Nuvio Clean rows",
                                "يعرض الأفلام والمسلسلات التي حفظتها في المكتبة صفاً في الرئيسية، الأحدث أولاً، بجانب صفوف نوفيو كلين",
                            ),
                            value = if (config.libraryRow) com.nuvio.tv.core.cleanstream.CleanText.t("On", "مفعّل") else com.nuvio.tv.core.cleanstream.CleanText.t("Off", "متوقف"),
                            onClick = { CleanStreamSettings.setLibraryRow(!config.libraryRow) },
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_head_help") {
                        SettingsSectionLabel(text = com.nuvio.tv.core.cleanstream.CleanText.t("Helping out", "المساعدة في التحسين"))
                    }
                    item(key = "cleanstream_quick_severity") {
                        val labels = mapOf("low" to com.nuvio.tv.core.cleanstream.CleanText.t("Mild (kissing)", "خفيف (قبلات)"), "medium" to com.nuvio.tv.core.cleanstream.CleanText.t("Moderate", "متوسط"), "high" to com.nuvio.tv.core.cleanstream.CleanText.t("Strong (explicit)", "قوي (صريح)"))
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Shield button marks scenes as", "زر الدرع يحدد المشاهد كـ"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("In the player, press the shield button when a kissing or sexual scene starts and again when it ends to share it", "في المشغل اضغط زر الدرع عند بداية مشهد قبلة أو مشهد جنسي ثم عند نهايته لمشاركته"),
                            value = labels[config.quickSeverity] ?: com.nuvio.tv.core.cleanstream.CleanText.t("Moderate", "متوسط"),
                            onClick = {
                                val order = listOf("low", "medium", "high")
                                val next = order[(order.indexOf(config.quickSeverity).coerceAtLeast(0) + 1) % order.size]
                                CleanStreamSettings.setQuickSeverity(next)
                            },
                            enabled = config.enabled,
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_crash_reports") {
                        SettingsToggleRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Send crash reports", "إرسال تقارير الأعطال"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("If the app crashes or Nuvio Clean hits an error, send a short report (app version, TV model, technical details) to the CleanStream server so it can be fixed. Web addresses are removed first", "إذا توقف التطبيق أو حدث خطأ، يُرسل تقرير قصير (نسخة التطبيق، طراز التلفاز، تفاصيل تقنية) إلى خادم كلين ستريم لإصلاحه. تُحذف عناوين الويب أولاً"),
                            checked = config.sendCrashReports,
                            onToggle = {
                                CleanStreamSettings.setSendCrashReports(!config.sendCrashReports)
                                if (!config.sendCrashReports) com.nuvio.tv.core.cleanstream.CrashRecorder.sendPendingInBackground()
                            },
                            modifier = Modifier
                        )
                    }
                    item(key = "cleanstream_head_editors") {
                        SettingsSectionLabel(text = com.nuvio.tv.core.cleanstream.CleanText.t("Editors", "المحررون"))
                    }
                    // The server row is hidden: users don't need to see or change the server address
                    item(key = "cleanstream_editor_key") {
                        SettingsActionRow(
                            title = com.nuvio.tv.core.cleanstream.CleanText.t("Editor key", "مفتاح المحرر"),
                            subtitle = com.nuvio.tv.core.cleanstream.CleanText.t("For trusted editors only. With the key from the server owner, your marks, confirmations, reports and timing fixes apply for everyone straight away", "للمحررين الموثوقين فقط. بالمفتاح من صاحب الخادم تُطبَّق علاماتك وتأكيداتك وتصحيحاتك على الجميع مباشرة"),
                            value = if (config.editorKey.isBlank()) com.nuvio.tv.core.cleanstream.CleanText.t("Not set", "غير مُدخل") else com.nuvio.tv.core.cleanstream.CleanText.t("Editor ✓", "محرر ✓"),
                            onClick = { showEditorDialog = true },
                            enabled = config.enabled,
                            modifier = Modifier
                        )
                    }
                    // Editors only: the AI picture check while watching (NudeNet)
                    if (config.editorKey.isNotBlank()) {
                        item(key = "cleanstream_ai_hints") {
                            SettingsToggleRow(
                                title = com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "Find possible scenes with AI (editors)",
                                    "البحث عن مشاهد محتملة بالذكاء الاصطناعي (للمحررين)",
                                ),
                                subtitle = com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "While you watch, the picture is checked every few seconds on this TV for possible nudity, sex and kissing. They are listed on the admin page to confirm; nothing is skipped and no pictures leave the TV",
                                    "أثناء المشاهدة تُفحص الصورة كل بضع ثوانٍ على هذا التلفاز بحثاً عن عُري أو جنس أو قبلات محتملة. تظهر في صفحة الإدارة للتأكيد؛ لا يُتخطى شيء ولا تغادر أي صورة التلفاز",
                                ),
                                checked = config.aiHintsEnabled,
                                onToggle = { CleanStreamSettings.setAiHintsEnabled(!config.aiHintsEnabled) },
                                modifier = Modifier
                            )
                        }
                        // Editors only: see every scene and judge it (nothing skipped or blurred on adults' profiles)
                        item(key = "cleanstream_validation_mode") {
                            SettingsToggleRow(
                                title = com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "Validation mode (editors)",
                                    "وضع التحقق (للمحررين)",
                                ),
                                subtitle = com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "On adults' profiles nothing is skipped or blurred. A tag names each scene while it plays, and after it a card asks whether it was right. Your answers also teach the AI. Children's profiles still skip",
                                    "في ملفات الكبار لا يُتخطى ولا يُموَّه شيء. تظهر علامة باسم كل مشهد أثناء عرضه، وبعده تسأل بطاقة هل كان صحيحاً. إجاباتك تعلّم الذكاء الاصطناعي أيضاً. ملفات الأطفال تبقى تتخطى",
                                ),
                                checked = config.validationMode,
                                onToggle = { CleanStreamSettings.setValidationMode(!config.validationMode) },
                                modifier = Modifier
                            )
                        }
                        item(key = "cleanstream_ai_alone_test") {
                            SettingsToggleRow(
                                title = com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "Test the AI alone (editors)",
                                    "اختبار الذكاء الاصطناعي وحده (للمحررين)",
                                ),
                                subtitle = com.nuvio.tv.core.cleanstream.CleanText.t(
                                    "On adults' profiles films play as if nobody had marked them: marked scenes are not skipped, so you see only what the AI hides. Word mutes still apply. Needs Find scenes with AI. Children's profiles are not affected",
                                    "في ملفات الكبار تُعرض الأفلام كأن أحداً لم يحدد مشاهدها: لا تُتخطى المشاهد المحددة، فترى فقط ما يخفيه الذكاء الاصطناعي. كتم الكلمات يبقى. يحتاج «إيجاد المشاهد بالذكاء الاصطناعي». ملفات الأطفال لا تتأثر",
                                ),
                                checked = config.aiAloneTest,
                                onToggle = { CleanStreamSettings.setAiAloneTest(!config.aiAloneTest) },
                                modifier = Modifier
                            )
                        }
                    }
                }
                SettingsVerticalScrollIndicators(state = listState)
            }
        }
    }

    if (showServerDialog) {
        CleanStreamTextDialog(
            title = "CleanStream server",
            subtitle = "For example https://cleanstream.example.com",
            currentValue = config.serverUrl,
            keyboardType = KeyboardType.Uri,
            resetLabel = "Use default",
            onSave = { value ->
                val url = value.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
                CleanStreamSettings.setServerUrl(url)
                showServerDialog = false
            },
            onReset = { CleanStreamSettings.setServerUrl(""); showServerDialog = false },
            onDismiss = { showServerDialog = false }
        )
    }

    parentPinFor?.let { action ->
        com.nuvio.tv.ui.screens.profile.CleanStreamParentPinGate(
            onUnlocked = {
                parentUnlocked = true
                parentPinFor = null
                action()
            },
            onCancel = { parentPinFor = null },
        )
    }

    if (showSkipChoices) {
        val profileId = CleanStreamSettings.currentProfileId
        com.nuvio.tv.ui.components.CleanStreamFilterDialog(
            title = com.nuvio.tv.core.cleanstream.CleanText.t(
                "What should Nuvio Clean skip on this profile?",
                "ما الذي يتخطاه نوفيو كلين في هذا الملف؟",
            ),
            initial = com.nuvio.tv.ui.components.currentFilterChoices(context, profileId),
            onSave = { skip ->
                com.nuvio.tv.ui.components.saveFilterChoices(context, profileId, skip)
                showSkipChoices = false
            },
            onDismiss = { showSkipChoices = false },
        )
    }

    if (showEditorDialog) {
        CleanStreamTextDialog(
            title = "Editor key",
            subtitle = "Enter the key the server owner created for you on the /admin page. Tip: the Google TV app on your phone can type or paste it",
            currentValue = config.editorKey,
            keyboardType = KeyboardType.Password,
            resetLabel = "Remove key",
            onSave = { value -> CleanStreamSettings.setEditorKey(value); showEditorDialog = false },
            onReset = { CleanStreamSettings.setEditorKey(""); showEditorDialog = false },
            onDismiss = { showEditorDialog = false }
        )
    }

    if (showWordsDialog) {
        CleanStreamTextDialog(
            title = "Extra words to mute",
            subtitle = "Separate words with commas. Each word is matched as a whole word, in any letter case",
            currentValue = config.customMuteWords,
            keyboardType = KeyboardType.Text,
            resetLabel = "Clear",
            onSave = { value -> CleanStreamSettings.setCustomMuteWords(value); showWordsDialog = false },
            onReset = { CleanStreamSettings.setCustomMuteWords(""); showWordsDialog = false },
            onDismiss = { showWordsDialog = false }
        )
    }
}

@Composable
private fun CleanStreamTextDialog(
    title: String,
    subtitle: String,
    currentValue: String,
    keyboardType: KeyboardType,
    resetLabel: String,
    onSave: (String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember(currentValue) { mutableStateOf(currentValue) }
    var isInputFocused by remember { mutableStateOf(false) }
    val inputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)

    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = subtitle,
        width = 700.dp
    ) {
        Card(
            onClick = { inputFocusRequester.requestFocus() },
            modifier = Modifier.fillMaxWidth().onFocusChanged { isInputFocused = it.isFocused || it.hasFocus },
            colors = CardDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundElevated,
                focusedContainerColor = NuvioTheme.colors.BackgroundElevated
            ),
            border = CardDefaults.border(
                border = Border(
                    border = androidx.compose.foundation.BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border),
                    shape = shape
                ),
                focusedBorder = Border(border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs), shape = shape)
            ),
            shape = CardDefaults.shape(shape),
            scale = CardDefaults.scale(focusedScale = 1f)
        ) {
            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = NuvioTheme.spacing.md)) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(inputFocusRequester)
                        .onKeyEvent { event ->
                            event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER &&
                                event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                        },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { keyboardController?.hide() }),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = NuvioTheme.colors.TextPrimary),
                    cursorBrush = SolidColor(
                        if (isInputFocused) NuvioTheme.colors.Primary
                        else androidx.compose.ui.graphics.Color.Transparent
                    )
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundElevated,
                    contentColor = NuvioTheme.colors.TextPrimary
                )
            ) { Text("Cancel") }
            Spacer(modifier = Modifier.width(NuvioTheme.spacing.sm))
            Button(
                onClick = onReset,
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundElevated,
                    contentColor = NuvioTheme.colors.TextPrimary
                )
            ) { Text(resetLabel) }
            Spacer(modifier = Modifier.width(NuvioTheme.spacing.sm))
            Button(
                onClick = { onSave(value) },
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundCard,
                    contentColor = NuvioTheme.colors.TextPrimary
                )
            ) { Text("Save") }
        }
    }
}
