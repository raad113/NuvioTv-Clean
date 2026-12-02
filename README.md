<div align="center">

  <h1>Nuvio Clean</h1>

  <p>A family-friendly Nuvio for <b>Android TV</b> that skips unwanted scenes and mutes bad language.</p>

  [Download](https://github.com/raad113/NuvioTv-Clean/releases/latest/download/NuvioTv-Clean.apk) · [All releases](https://github.com/raad113/NuvioTv-Clean/releases) · [العربية](#arabic)

</div>

> **This app is for TVs only.** It runs on Android TV and Google TV devices: Google TV Streamer, Chromecast with Google TV, Mi Box, Fire TV, NVIDIA Shield, and TVs with Android TV or Google TV built in. It is made for a TV remote and will not work properly on a phone, tablet or computer. Versions for Android phones and for Windows are planned.

## Install

**Downloader code: `2307851`** (or open aftv.news/2307851)

1. Install the **Downloader** app from your TV's app store.
2. Open it, enter **2307851** and press **Go**.
3. Install the app when the download finishes.

You can also type this link into Downloader:

```
https://github.com/raad113/NuvioTv-Clean/releases/latest/download/NuvioTv-Clean.apk
```

The code always gets the newest **stable** version. After that, the app tells you when an update is available, and updates install over the old version without losing your settings.

**Stable and Nightly.** Every new build is first published as a *nightly* for testing. Once a nightly has been tested it becomes the *stable* version. The app follows Stable unless you choose **Nightly** under Settings > About > Update channel.

## How to use it

### The keys you need

Any TV remote works. You only need OK, the arrows and Back.

![The keys Nuvio Clean uses on a TV remote](assets/readme/clean-remote.svg)

### During a film

When a flagged scene comes, a small card appears in the bottom-right corner with its first button selected. Left and right move between its buttons, OK presses one, and **Back** closes the card and gives the remote back to the film:

![The scene card in the bottom-right corner of the screen](assets/readme/clean-scene-card.svg)

| While the scene plays | |
|---|---|
| **Skip** | Skips it. For 6 seconds you can still press **↩ Go back** to see it, or **✗ Wrong** (not a scene, or the wrong time). |
| **Don't skip** | Lets it play. The card hides until the scene ends. |
| **✕** | Closes the card. The scene plays and nothing is asked afterwards. |

When a scene you watched ends, the card asks **"Was it right?"** for 15 seconds: **✓ Right** confirms it for everyone, **✗ Wrong** asks *Not a scene* or *Wrong time* (which opens the timing panel), and **✕** or **Back** closes it. You only judge a scene after seeing it.

Strong language is muted by itself, both from the skip data and from the subtitles.

### Children's profiles

Set a child's profile to **Skip by itself** (Settings > Nuvio Clean > How scenes are handled). Every flagged scene is then skipped with only a short "Skipped a scene" message. There is no card and no way to go back to a skipped scene.

### If the skip server can't be reached

The app keeps the skips of every film it has played on the TV, so a film you have watched before is still skipped without internet. If a film has nothing saved, the app shows that **scenes won't be skipped** and keeps trying in the background. A children's profile is paused as well, and plays on only when someone presses Play.

### Mark a scene that was missed

![Marking a scene: hold OK, press OK, choose what it was](assets/readme/clean-marking.svg)

1. When the scene starts, **hold OK** for a second. A red "Marking" tag appears.
2. When it ends, **press OK** once.
3. Choose what it was: Kissing, Nudity, Sex, Violence or Language (language is muted instead of skipped). **Cancel** sends nothing.

### Skips come too early or too late

Open the **timer button** in the player controls and move the scenes earlier or later. This moves only the scenes that have no timing information, which are mostly imported ones. Your fix is shared with others who have the same version of the film. **Send sync report** in the same panel helps the developer find timing problems.

### Tags on posters

![Shield and release tags on posters](assets/readme/clean-posters.svg)

- **Solid shield:** the film has confirmed scenes, so it plays clean.
- **Faded shield:** it only has unconfirmed scenes so far.
- **Release tab** (for example "Out in 12 days", "Digital tomorrow", "In cinemas"): only on titles that are not out yet.

The **Nuvio Clean rows** come first on Home. You can turn that off in Settings > Nuvio Clean.

### Arabic

Settings > Nuvio Clean > **Nuvio Clean language / لغة نوفيو كلين** switches the scene card, messages and timing panel to Arabic (for example, Skip becomes تخطي).

### Trusted editors

The server owner can give trusted people an **editor key** (Settings > Nuvio Clean > Editor key). An editor's confirmations, reports and marks count for everyone straight away. An editor can also hold OK on a film poster and choose **confirm all scenes** or **mark scenes unconfirmed**. Every editor decision can be undone on the server's admin page.

## Credits and legal

Built on [NuvioTV Reshaped](https://github.com/DavidVamaiotu/NuvioTV-Reshaped) and [NuvioTV](https://github.com/tapframe/NuvioTV), and includes all their features. Unofficial and not supported by the Nuvio or Reshaped teams. Licensed under [GPL v3](./LICENSE). Uses the TMDB API but is not endorsed or certified by TMDB. The editors' AI scene hints use [NudeNet](https://github.com/notAI-tech/NudeNet) (AGPL-3.0; its licence ships with the model in `app/src/main/assets/nudenet/`). Profile pictures are Microsoft's Fluent Emoji (MIT). Nuvio Clean uses Trakt but is not endorsed or certified by Trakt. See the [privacy policy](./PRIVACY.md).

The app plays media only from add-ons or sources you choose, and hosts nothing. Use it only for content you are allowed to watch. Build details are in [NUVIOTV_CLEAN.md](./NUVIOTV_CLEAN.md).

---

<a id="arabic"></a>

<div dir="rtl">

## نوفيو كلين بالعربية

نسخة عائلية من تطبيق Nuvio لأجهزة **Android TV**، تتخطى المشاهد غير المرغوبة وتكتم الألفاظ السيئة.

> **هذا التطبيق لأجهزة التلفاز فقط.** يعمل على أجهزة Android TV وGoogle TV مثل Google TV Streamer وChromecast مع Google TV وMi Box وFire TV وNVIDIA Shield، وعلى أجهزة التلفاز التي تحتوي على Android TV أو Google TV. صُمم للتحكم بريموت التلفاز، ولن يعمل جيدًا على الهاتف أو الجهاز اللوحي أو الكمبيوتر. نخطط لإصدار نسخة لهواتف Android ونسخة لنظام Windows.

### التثبيت

**رمز Downloader: `2307851`**

1. ثبّت تطبيق **Downloader** من متجر تطبيقات التلفاز.
2. افتحه واكتب **2307851** ثم اضغط **Go**.
3. ثبّت التطبيق عند انتهاء التحميل.

ويمكنك بدلًا من الرمز كتابة هذا الرابط في Downloader:

</div>

```
https://github.com/raad113/NuvioTv-Clean/releases/latest/download/NuvioTv-Clean.apk
```

<div dir="rtl">

الرمز يجلب دائمًا أحدث إصدار **مستقر**، وبعدها يخبرك التطبيق بوجود تحديث، ويُثبَّت التحديث فوق القديم دون أن تفقد إعداداتك.

**المستقر والتجريبي الليلي:** تُنشر كل نسخة جديدة أولًا كنسخة ليلية (Nightly) للتجربة، وبعد تجربتها تصبح هي النسخة المستقرة. يتبع التطبيق النسخ المستقرة ما لم تختر **Nightly** من الإعدادات > حول > قناة التحديث.

### طريقة الاستخدام

**الأزرار:** يكفي أي ريموت تلفاز: OK والأسهم وزر الرجوع (انظر الصورة في القسم الإنجليزي أعلاه).

| الزر | الوظيفة |
|---|---|
| الضغط مطولًا على **OK** | بدء تحديد مشهد (أثناء الفيديو والأزرار مخفية) |
| الضغط على **OK** | إنهاء التحديد، وإلا فهو تشغيل وإيقاف مؤقت كالمعتاد |
| **◀ ▶** | التقديم والتأخير، وعند ظهور البطاقة التنقل بين أزرارها |
| **رجوع** | إغلاق البطاقة دون إرسال شيء |

**أثناء الفيلم:** عند مشهد مُعلَّم تظهر بطاقة صغيرة في الزاوية السفلية اليمنى وزرها الأول محدد. اليمين واليسار للتنقل بين أزرارها، وOK للضغط، و**رجوع** يغلقها ويعيد الريموت للفيلم:

| أثناء المشهد | |
|---|---|
| **تخطي** | يتخطاه، ولمدة 6 ثوانٍ يمكنك الضغط على **↩ رجوع للمشهد** لمشاهدته أو **✗ خطأ** (ليس مشهدًا أو التوقيت خاطئ) |
| **لا تتخطَّ** | يتركه يُعرض، وتختفي البطاقة حتى نهاية المشهد |

بعد انتهاء مشهد شاهدته تسألك البطاقة **"هل كان صحيحًا؟"** لمدة 15 ثانية: **✓ صحيح** يؤكده للجميع، و**✗ خطأ** يسأل: ليس مشهدًا أو توقيت خاطئ، و**✕** أو **رجوع** يغلقها. فأنت تحكم على المشهد بعد مشاهدته فقط. وتُكتم الألفاظ البذيئة تلقائيًا.

**ملفات الأطفال:** اختر **تخطٍّ تلقائي (للأطفال)** من الإعدادات > نوفيو كلين > طريقة التعامل مع المشاهد. يُتخطى عندها كل مشهد مع رسالة قصيرة فقط، دون بطاقة ودون إمكانية الرجوع إلى المشهد.

**إذا تعذر الوصول إلى خادم التخطي:** يحفظ التطبيق على التلفاز مشاهد التخطي لكل فيلم شغّله، فيستمر التخطي في فيلم شاهدته من قبل حتى دون إنترنت. وإذا لم يكن للفيلم شيء محفوظ، يظهر التطبيق أنه **لن يتم تخطي المشاهد** ويواصل المحاولة في الخلفية، ويوقف ملف الأطفال مؤقتًا ولا يتابع إلا عندما يضغط أحد على تشغيل.

**تحديد مشهد فات المجتمع:**
1. عند بداية المشهد اضغط مطولًا على **OK**، فتظهر علامة حمراء "جاري التحديد".
2. عند نهايته اضغط **OK** مرة واحدة.
3. اختر نوعه: تقبيل أو عري أو جنس أو عنف أو ألفاظ (الألفاظ تُكتم بدل التخطي). و**إلغاء** لا يرسل شيئًا.

**التخطي مبكر أو متأخر:** افتح **زر المؤقت** في أزرار المشغّل وحرّك المشاهد. يحرك هذا المشاهد التي ليس لها معلومات توقيت فقط (غالبًا المستوردة)، ويُشارك تصحيحك مع من لديهم النسخة نفسها. ويساعد زر **إرسال تقرير التوقيت** المطوّر في إيجاد المشاكل.

**العلامات على الملصقات:**
- **درع ممتلئ:** للفيلم مشاهد مؤكدة، فيُعرض نظيفًا.
- **درع باهت:** له مشاهد غير مؤكدة فقط حتى الآن.
- **شريط الإصدار** (مثل "يصدر بعد 12 يومًا" أو "في السينما"): يظهر فقط للأعمال التي لم تصدر بعد.

صفوف نوفيو كلين تظهر أولًا في الصفحة الرئيسية، ويمكن إيقاف ذلك من الإعدادات > نوفيو كلين.

**العربية:** من الإعدادات > نوفيو كلين > **لغة نوفيو كلين** تصبح بطاقة المشهد والرسائل ولوحة التوقيت بالعربية.

**المحررون الموثوقون:** يمنح مالك الخادم الأشخاص الموثوقين **مفتاح محرر** (الإعدادات > نوفيو كلين > مفتاح المحرر). تُطبق تأكيدات المحرر وبلاغاته وتحديداته للجميع فورًا، ويمكنه الضغط مطولًا على OK فوق ملصق فيلم واختيار **تأكيد كل المشاهد** أو **إلغاء تأكيد المشاهد**. ويمكن التراجع عن أي قرار من صفحة إدارة الخادم.

### الحقوق والجانب القانوني

مبني على NuvioTV Reshaped وNuvioTV ويتضمن جميع مزاياهما، وهو غير رسمي ولا يدعمه فريق Nuvio أو Reshaped. مرخّص بموجب GPL v3، ويستخدم واجهة TMDB دون أن تعتمده TMDB أو تصادق عليه. ويستخدم Nuvio Clean خدمة Trakt دون أن تعتمده Trakt أو تصادق عليه.

يشغّل التطبيق المحتوى فقط من الإضافات أو المصادر التي تختارها، ولا يستضيف أي محتوى. استخدمه فقط لمشاهدة ما يحق لك مشاهدته.

</div>
