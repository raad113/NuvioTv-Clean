package com.nuvio.tv.core.cleanstream

/**
 * NuvioTv-Clean: Arabic names for the server's collections and folders (December 2026,
 * the owner's request: with Arabic chosen, Home still showed "Movies", "Popular",
 * "Franchises"...). The server sends the names in English and they are saved that way;
 * they are translated only when drawn, so switching back to English still works.
 * A name not listed here (a collection the viewer made) is shown as it is.
 */
object CleanStreamTitles {
    private val ARABIC = mapOf(
        // Collections
        "CleanStream" to "نوفيو كلين",
        "Nuvio Clean" to "نوفيو كلين",
        "Movies" to "أفلام",
        "TV Shows" to "مسلسلات",
        "Decades" to "العقود",
        "Streaming" to "منصات البث",
        "Family & Animation" to "العائلة والرسوم المتحركة",
        "Franchises" to "السلاسل الشهيرة",
        "Documentaries & Nature" to "الوثائقيات والطبيعة",
        "Directors" to "المخرجون",
        "Genres" to "التصنيفات",
        // Nuvio Clean folders
        "Clean and Ready" to "نظيف وجاهز",
        "Recently Added Skips" to "أُضيف مؤخراً",
        "Marked by Viewers" to "حدّدها المشاهدون",
        "Imported, Not Checked Yet" to "مستوردة، لم تُراجع بعد",
        "TV Shows with Skips" to "مسلسلات منقّاة",
        "New Digital Releases" to "إصدارات رقمية جديدة",
        // Movies / TV Shows
        "Popular" to "الأكثر شعبية",
        "Trending" to "الرائج الآن",
        "Top Rated" to "الأعلى تقييماً",
        "Family" to "عائلي",
        "Animation" to "رسوم متحركة",
        "Sci-Fi & Fantasy" to "خيال علمي وفانتازيا",
        "Documentaries" to "وثائقيات",
        "IMDb Top Rated" to "الأعلى تقييماً في IMDb",
        "1001 Greatest Movies" to "أعظم 1001 فيلم",
        "Kids" to "أطفال",
        "UK Drama" to "دراما بريطانية",
        "Best of British" to "أفضل الأعمال البريطانية",
        "British Comedy" to "كوميديا بريطانية",
        // Decades
        "2020s" to "2020 – 2029",
        "2010s" to "2010 – 2019",
        "2000s" to "2000 – 2009",
        "1990s" to "التسعينيات",
        "1980s" to "الثمانينيات",
        // Streaming
        "Netflix" to "نتفليكس",
        "Prime Video" to "برايم فيديو",
        "Disney+" to "ديزني+",
        "Apple TV+" to "آبل تي في+",
        "Paramount+" to "باراماونت+",
        "HBO Max" to "إتش بي أو ماكس",
        "Starz" to "ستارز",
        // Family & Animation
        "Pixar" to "بيكسار",
        "Pixar Shorts" to "أفلام بيكسار القصيرة",
        "Disney" to "ديزني",
        "DreamWorks" to "دريم ووركس",
        "Studio Ghibli" to "استوديو جيبلي",
        "Kids & Family Top 100" to "أفضل 100 فيلم للأطفال والعائلة",
        "Family Animation" to "رسوم متحركة عائلية",
        "Top Animation" to "أفضل الرسوم المتحركة",
        "Julia Donaldson" to "جوليا دونالدسون",
        // Franchises
        "Star Wars" to "حرب النجوم",
        "Marvel" to "مارفل",
        "DC" to "دي سي",
        "Wizarding World" to "عالم السحرة",
        "Middle-earth" to "الأرض الوسطى",
        "Jurassic Park" to "الحديقة الجوراسية",
        "Indiana Jones" to "إنديانا جونز",
        "James Bond" to "جيمس بوند",
        "Men in Black" to "رجال في الأسود",
        "The Hunger Games" to "ألعاب الجوع",
        "The Matrix" to "ذا ماتريكس",
        "Planet of the Apes" to "كوكب القردة",
        "Rocky" to "روكي",
        "Battlestar Galactica" to "باتلستار غالاكتيكا",
        "Monty Python" to "مونتي بايثون",
        // Documentaries & Nature
        "David Attenborough" to "ديفيد أتنبره",
        "BBC Earth" to "بي بي سي إيرث",
        "Nature" to "الطبيعة",
        "Brian Cox" to "برايان كوكس",
        "Space" to "الفضاء",
        "Best Documentaries" to "أفضل الوثائقيات",
        "Documentaries of the Decade" to "وثائقيات العقد",
        // Directors
        "Steven Spielberg" to "ستيفن سبيلبرغ",
        "Christopher Nolan" to "كريستوفر نولان",
        "James Cameron" to "جيمس كاميرون",
        "Ron Howard" to "رون هوارد",
        "Tim Burton" to "تيم بيرتون",
        "Ridley Scott" to "ريدلي سكوت",
        "Wes Anderson" to "ويس أندرسون",
        "M. Night Shyamalan" to "إم. نايت شيامالان",
        "Danny Boyle" to "داني بويل",
        "Coen Brothers" to "الأخوان كوين",
        "Stanley Kubrick" to "ستانلي كوبريك",
        "Martin Scorsese" to "مارتن سكورسيزي",
        "Oliver Stone" to "أوليفر ستون",
        "Quentin Tarantino" to "كوينتن تارانتينو",
        // Genres
        "Action" to "أكشن",
        "Comedy" to "كوميديا",
        "Fantasy" to "فانتازيا",
        "Sci-Fi" to "خيال علمي",
        "Mystery" to "غموض",
        "Thrillers" to "إثارة",
        "Romance" to "رومانسي",
        "Musicals" to "أفلام موسيقية",
        "Westerns" to "أفلام الغرب الأمريكي",
        "War" to "حروب",
        "Martial Arts" to "فنون قتالية",
        "Courtroom" to "دراما المحاكم",
        "Period Drama" to "دراما تاريخية",
        "British Crime" to "جريمة بريطانية",
        "Horror" to "رعب",
        "Anime" to "أنمي",
        // Rows of the Nuvio Clean add-on, by the names the server gives them
        "CleanStream - Recently Added" to "نوفيو كلين - أُضيف مؤخراً",
        "CleanStream - Marked by viewers, waiting for a check" to "نوفيو كلين - حدّدها المشاهدون، بانتظار التحقق",
        "CleanStream - Imported, not checked yet" to "نوفيو كلين - مستوردة، لم تُراجع بعد",
        "CleanStream - By Year" to "نوفيو كلين - حسب السنة",
        "New digital releases" to "إصدارات رقمية جديدة",
        "CleanStream Discover" to "نوفيو كلين - اكتشف",
        "CleanStream - TV Shows" to "نوفيو كلين - المسلسلات",
        "CleanStream - All Movies" to "نوفيو كلين - كل الأفلام",
    )

    /** [name] in Arabic when [arabic] is true and a translation is known; otherwise [name]. */
    fun display(name: String, arabic: Boolean): String =
        if (!arabic) name else ARABIC[name.trim()] ?: name

    /** [name] in the language chosen for Nuvio Clean. */
    fun display(name: String): String = display(name, CleanStreamSettings.current.arabic)
}
