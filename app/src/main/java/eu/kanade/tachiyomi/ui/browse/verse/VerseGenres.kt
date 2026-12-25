package eu.kanade.tachiyomi.ui.browse.verse

import dev.icerock.moko.resources.StringResource
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_genre_action
import tachiyomi.i18n.verse_genre_adventure
import tachiyomi.i18n.verse_genre_comedy
import tachiyomi.i18n.verse_genre_dementia
import tachiyomi.i18n.verse_genre_demons
import tachiyomi.i18n.verse_genre_drama
import tachiyomi.i18n.verse_genre_ecchi
import tachiyomi.i18n.verse_genre_fantasy
import tachiyomi.i18n.verse_genre_game
import tachiyomi.i18n.verse_genre_harem
import tachiyomi.i18n.verse_genre_historical
import tachiyomi.i18n.verse_genre_horror
import tachiyomi.i18n.verse_genre_isekai
import tachiyomi.i18n.verse_genre_josei
import tachiyomi.i18n.verse_genre_magic
import tachiyomi.i18n.verse_genre_mahou_shoujo
import tachiyomi.i18n.verse_genre_martial_arts
import tachiyomi.i18n.verse_genre_mecha
import tachiyomi.i18n.verse_genre_military
import tachiyomi.i18n.verse_genre_music
import tachiyomi.i18n.verse_genre_mystery
import tachiyomi.i18n.verse_genre_parody
import tachiyomi.i18n.verse_genre_police
import tachiyomi.i18n.verse_genre_psychological
import tachiyomi.i18n.verse_genre_romance
import tachiyomi.i18n.verse_genre_samurai
import tachiyomi.i18n.verse_genre_school_life
import tachiyomi.i18n.verse_genre_sci_fi
import tachiyomi.i18n.verse_genre_seinen
import tachiyomi.i18n.verse_genre_shoujo
import tachiyomi.i18n.verse_genre_shoujo_ai
import tachiyomi.i18n.verse_genre_shounen
import tachiyomi.i18n.verse_genre_shounen_ai
import tachiyomi.i18n.verse_genre_slice_of_life
import tachiyomi.i18n.verse_genre_space
import tachiyomi.i18n.verse_genre_sports
import tachiyomi.i18n.verse_genre_super_power
import tachiyomi.i18n.verse_genre_supernatural
import tachiyomi.i18n.verse_genre_thriller
import tachiyomi.i18n.verse_genre_vampire
import tachiyomi.i18n.verse_genre_yaoi
import tachiyomi.i18n.verse_genre_yuri
import java.text.Normalizer

/**
 * Canonical genre vocabulary for Discover and search. Trending works
 * carry AniList's English genre names; sources name the same genres in
 * their own language and spelling. Every comparison goes through
 * [normalize] plus the synonym table below, so "Romance" still matches
 * a source filter called "رومانسي", "Romantiek" or "恋愛".
 *
 * Canonical names stay in AniList English inside state; only the chip
 * label is localized through [labelRes].
 */
object VerseGenres {

    /**
     * Canonical genre vocabulary: AniList's 18 first, in AniList's
     * own order, then the genres and demographics sources actually
     * tag with (MAL-style tags and audience labels), so a source
     * tag like "Shounen" or "Isekai" labels and matches instead of
     * falling through as an unknown raw string.
     */
    val canonical: List<String> = listOf(
        "Action",
        "Adventure",
        "Comedy",
        "Drama",
        "Ecchi",
        "Fantasy",
        "Horror",
        "Mahou Shoujo",
        "Mecha",
        "Music",
        "Mystery",
        "Psychological",
        "Romance",
        "Sci-Fi",
        "Slice of Life",
        "Sports",
        "Supernatural",
        "Thriller",
        "Martial Arts",
        "Isekai",
        "Historical",
        "Harem",
        "School Life",
        "Game",
        "Military",
        "Super Power",
        "Shounen",
        "Seinen",
        "Shoujo",
        "Josei",
        "Parody",
        "Vampire",
        "Demons",
        "Magic",
        "Police",
        "Samurai",
        "Space",
        "Dementia",
        "Yaoi",
        "Yuri",
        "Shounen Ai",
        "Shoujo Ai",
    )

    /**
     * Synonyms per canonical genre, written in their source language.
     * Keys are normalized at lookup time, so accents and case in the
     * entries here do not matter.
     */
    private val synonyms: Map<String, List<String>> = mapOf(
        "Action" to listOf(
            "aksiyon", "acción", "ação", "aksyon", "aksi", "azione", "akcja", "akce", "actie",
            "aksjon", "toiminta", "акшен", "экшен", "боевик", "екшн", "бойовик", "أكشن", "اكشن",
            "حركة", "قتال", "اکشن", "एक्शन", "アクション", "액션", "动作", "動作", "hành động",
            "แอ็คชั่น", "akcija", "acțiune", "δράση", "פעולה",
        ),
        "Adventure" to listOf(
            "macera", "aventura", "aventura", "avventura", "aventure", "abenteuer", "przygoda",
            "avontuur", "äventyr", "eventyr", "seikkailu", "приключения", "пригоди", "مغامرة",
            "مغامرات", "ماجراجویی", "साहसिक", "冒険", "모험", "冒险", "冒險", "phiêu lưu",
            "ผจญภัย", "petualangan", "avantură", "περιπέτεια", "הרפתקה", "kaland", "dobrodružství",
        ),
        "Comedy" to listOf(
            "komedi", "comedia", "comédia", "commedia", "comédie", "komödie", "komedia",
            "komedie", "komedi", "komedia", "комедия", "комедія", "كوميديا", "كوميدي", "کمدی",
            "कॉमेडी", "コメディ", "코미디", "喜剧", "喜劇", "hài hước", "ตลก", "komedija",
            "comedie", "κωμωδία", "קומדיה", "vígjáték", "humor",
        ),
        "Drama" to listOf(
            "dram", "drama", "dramma", "drame", "drama", "dramat", "drama", "драма", "دراما",
            "درام", "ड्रामा", "ドラマ", "드라마", "剧情", "劇情", "chính kịch", "ดราม่า",
            "δράμα", "דרמה", "dráma",
        ),
        "Ecchi" to listOf(
            "ecchi", "etchi", "этти", "етті", "إيتشي", "ايتشي", "اچی", "एचि", "エッチ", "에치",
            "色情", "擦边", "เอจจิ",
        ),
        "Fantasy" to listOf(
            "fantezi", "fantasía", "fantasia", "fantasy", "fantastique", "fantasy", "fantasy",
            "фэнтези", "фентезі", "فانتازيا", "خيال", "فانتزی", "फैंटेसी", "ファンタジー",
            "판타지", "奇幻", "幻想", "kỳ ảo", "แฟนตาซี", "fantasi", "fantazie", "fantázia",
            "φαντασία", "פנטזיה",
        ),
        "Horror" to listOf(
            "korku", "terror", "terror", "horror", "horreur", "horror", "horror", "ужасы",
            "хоррор", "жахи", "رعب", "ترسناک", "हॉरर", "ホラー", "공포", "호러", "恐怖",
            "kinh dị", "สยองขวัญ", "horor", "groază", "τρόμος", "אימה", "hrůza", "iszony",
        ),
        "Mahou Shoujo" to listOf(
            "mahou shoujo", "magical girl", "magical girls", "فتيات ساحرات", "ماهو شوجو",
            "ماهو شوجو", "महो शोजो", "魔法少女", "마법소녀", "魔法少女", "สาวน้อยเวทมนตร์",
            "mağical girl",
        ),
        "Mecha" to listOf(
            "mecha", "mecha", "meka", "ميكا", "روبوتات", "مکا", "मेका", "メカ", "메카", "机甲",
            "機甲", "หุ่นยนต์", "robot",
        ),
        "Music" to listOf(
            "müzik", "música", "música", "musica", "musique", "musik", "muzyka", "muziek",
            "musik", "musiikki", "музыка", "музика", "موسيقى", "موسیقی", "संगीत", "音楽",
            "음악", "音乐", "音樂", "âm nhạc", "ดนตรี", "musik", "muzică", "μουσική", "מוזיקה",
            "zene", "hudba",
        ),
        "Mystery" to listOf(
            "gizem", "misterio", "mistério", "mistero", "mystère", "mysterium", "tajemnica",
            "mysterie", "mysterium", "mysteeri", "мистика", "тайна", "містика", "غموض",
            "معمایی", "रहस्य", "ミステリー", "미스터리", "悬疑", "懸疑", "bí ẩn", "ลึกลับ",
            "misteri", "mister", "μυστήριο", "מסתורין", "rejtély", "záhada",
        ),
        "Psychological" to listOf(
            "psikolojik", "psicológico", "psicológico", "psicologico", "psychologique",
            "psychologisch", "psychologiczny", "psychologisch", "psykologisk", "psykologinen",
            "психологический", "психологічний", "نفسي", "روانشناختی", "मनोवैज्ञानिक", "心理",
            "심리", "心理", "tâm lý", "จิตวิทยา", "psikologis", "psihologic", "ψυχολογικό",
            "פסיכולוגי", "pszichológiai", "psychologický",
        ),
        "Romance" to listOf(
            "romantizm", "romantik", "romance", "romance", "romantico", "romanze", "romantik",
            "romans", "romantiek", "romantik", "romantiikka", "романтика", "романтика",
            "رومانسي", "رومانسية", "حب", "عاشقانه", "रोमांस", "恋愛", "ロマンス", "로맨스",
            "爱情", "愛情", "浪漫", "lãng mạn", "โรแมนติก", "romansa", "romantic",
            "ρομαντικό", "רומנטיקה", "romantika",
        ),
        "Sci-Fi" to listOf(
            "bilim kurgu", "ciencia ficción", "ficção científica", "fantascienza",
            "science-fiction", "science fiction", "science fiction", "sciencefiction",
            "science fiction", "tieteisfiktio", "фантастика", "научная фантастика",
            "фантастика", "خيال علمي", "علمی تخیلی", "विज्ञान कथा", "sf", "サイエンスフィクション",
            "sf", "科幻", "khoa học viễn tưởng", "ไซไฟ", "fiksi ilmiah", "sf", "επιστημονική φαντασία",
            "מדע בדיוני",
        ),
        "Slice of Life" to listOf(
            "günlük yaşam", "recuentos de la vida", "slice of life", "slice of life",
            "tranche de vie", "slice of life", "okruchy życia", "slice of life", "slice of life",
            "arkielämä", "повседневность", "повсякденність", "شريحة من الحياة", "حياة يومية",
            "برشی از زندگی", "स्लाइस ऑफ लाइफ", "日常", "일상", "日常", "đời thường",
            "ชีวิตประจำวัน", "slice of life", "felie de viață", "καθημερινότητα", "חיי יום יום",
            "daily life",
        ),
        "Sports" to listOf(
            "spor", "deportes", "esporte", "esportes", "sport", "sport", "sport", "sport",
            "sport", "urheilu", "спорт", "спорт", "رياضة", "رياضي", "ورزشی", "खेल", "スポーツ",
            "스포츠", "运动", "運動", "thể thao", "กีฬา", "olahraga", "sport", "αθλητικό",
            "ספורט", "sport", "šport",
        ),
        "Supernatural" to listOf(
            "doğaüstü", "sobrenatural", "sobrenatural", "soprannaturale", "surnaturel",
            "übernatürlich", "nadprzyrodzone", "bovennatuurlijk", "övernaturlig",
            "yliluonnollinen", "сверхъестественное", "надприродне", "خارق للطبيعة", "خارق",
            "ماورایی", "अलौकिक", "超常", "オカルト", "초자연", "超自然", "siêu nhiên",
            "เหนือธรรมชาติ", "supernatural", "supranatural", "υπερφυσικό", "על טבעי",
            "természetfeletti", "nadpřirozené",
        ),
        "Thriller" to listOf(
            "gerilim", "suspenso", "suspense", "thriller", "thriller", "thriller", "thriller",
            "thriller", "thriller", "jännitys", "триллер", "трилер", "إثارة", "تشويق", "هیجانی",
            "थ्रिलर", "スリラー", "스릴러", "惊悚", "驚悚", "giật gân", "ระทึกขวัญ", "thriller",
            "thriller", "θρίλερ", "מותחן", "thriller",
        ),
        "Martial Arts" to listOf(
            "martial arts", "dövüş sanatları", "artes marciales", "artes marciais",
            "arti marziali", "arts martiaux", "kampfsport", "sztuki walki", "vechtsport",
            "kampsport", "kamppailulajit", "боевые искусства", "бойові мистецтва",
            "فنون قتالية", "فنون رزمی", "मार्शल आर्ट", "武術", "格闘", "무술", "격투", "武术",
            "武術", "võ thuật", "ศิลปะการต่อสู้", "seni bela diri", "arte marțiale",
            "πολεμικές τέχνες", "אמנויות לחימה", "harcművészet", "bojová umění", "wuxia",
            "murim", "موريم",
        ),
        "Isekai" to listOf(
            "isekai", "isekaï", "исэкай", "исекай", "ісекай", "إيسيكاي", "ايسيكاي", "ایسکای",
            "इसेकाई", "異世界", "이세계", "异世界", "異世界", "thế giới khác", "ต่างโลก",
            "dunia lain", "altă lume", "άλλος κόσμος", "עולם אחר", "másik világ",
            "jiný svět", "reincarnation", "transmigration", "تجسد", "تناسخ",
        ),
        "Historical" to listOf(
            "tarihi", "histórico", "histórico", "storico", "historique", "historisch",
            "historyczny", "historisch", "historisk", "historiallinen", "исторический",
            "історичний", "تاريخي", "تاریخی", "ऐतिहासिक", "歴史", "時代", "역사", "사극",
            "历史", "歷史", "lịch sử", "ประวัติศาสตร์", "sejarah", "istoric", "ιστορικό",
            "היסטורי", "történelmi", "historický", "period", "عصر قديم",
        ),
        "Harem" to listOf(
            "harem", "harém", "harem", "harem", "harem", "harem", "harem", "гарем", "гарем",
            "حريم", "حرمسرا", "हरम", "ハーレム", "하렘", "后宫", "後宮", "hậu cung", "ฮาเร็ม",
            "harem", "harem", "χαρέμι", "הרמון", "hárem", "harém", "reverse harem",
        ),
        "School Life" to listOf(
            "school life", "school", "okul hayatı", "vida escolar", "vida escolar",
            "vita scolastica", "vie scolaire", "schulleben", "życie szkolne", "schoolleven",
            "skolliv", "kouluelämä", "школьная жизнь", "шкільне життя", "حياة مدرسية",
            "مدرسة", "زندگی مدرسه‌ای", "स्कूल जीवन", "学園", "学校", "학원", "학교", "校园",
            "校園", "học đường", "โรงเรียน", "kehidupan sekolah", "viață școlară",
            "σχολική ζωή", "חיי בית ספר", "iskolai élet", "školní život", "academy",
            "أكاديمية",
        ),
        "Game" to listOf(
            "game", "games", "oyun", "juego", "jogo", "gioco", "jeu", "spiel", "gra",
            "spel", "spel", "peli", "игра", "игры", "гра", "لعبة", "ألعاب", "بازی", "खेल",
            "ゲーム", "게임", "游戏", "遊戲", "trò chơi", "เกม", "permainan", "joc",
            "παιχνίδι", "משחק", "játék", "hra", "video game", "gaming", "ألعاب فيديو",
        ),
        "Military" to listOf(
            "military", "askeri", "militar", "militar", "militare", "militaire",
            "militär", "wojskowy", "militair", "militär", "sotilaallinen", "военный",
            "військовий", "عسكري", "جيش", "نظامی", "सैन्य", "ミリタリー", "군사", "军事",
            "軍事", "quân sự", "ทหาร", "militer", "militar", "στρατιωτικό", "צבאי",
            "katonai", "vojenský", "war", "حرب",
        ),
        "Super Power" to listOf(
            "super power", "super powers", "superpower", "süper güç", "superpoder",
            "superpoder", "superpoteri", "super-pouvoir", "superkraft", "supermoce",
            "superkracht", "superkraft", "superkyky", "сверхспособности", "суперсила",
            "قوى خارقة", "قدرت فوق‌العاده", "सुपर पावर", "超能力", "초능력", "超能力",
            "siêu năng lực", "พลังพิเศษ", "kekuatan super", "superputere", "υπερδύναμη",
            "כוח על", "szupererő", "superschopnosti", "powers", "قدرات خارقة",
        ),
        "Shounen" to listOf(
            "shounen", "shonen", "shōnen", "şonen", "shounen", "shounen", "shounen",
            "shounen", "shounen", "shounen", "shounen", "shounen", "shounen", "сьонен",
            "сёнен", "شونين", "شونن", "शोनेन", "少年", "소년", "少年", "thiếu niên",
            "โชเน็น", "shounen", "shounen", "σόνεν", "שונן", "shounen", "šónen",
        ),
        "Seinen" to listOf(
            "seinen", "seinen", "seinen", "seinen", "seinen", "seinen", "seinen",
            "seinen", "seinen", "seinen", "seinen", "seinen", "seinen", "сейнен",
            "сейнен", "سينين", "سینن", "सेनेन", "青年", "청년", "青年", "thanh niên",
            "เซเน็น", "seinen", "seinen", "σέινεν", "סיינן", "seinen", "seinen",
        ),
        "Shoujo" to listOf(
            "shoujo", "shojo", "shōjo", "şojo", "shoujo", "shoujo", "shoujo", "shoujo",
            "shoujo", "shoujo", "shoujo", "shoujo", "shoujo", "сьодзьо", "сёдзё",
            "شوجو", "شوجو", "शोजो", "少女", "소녀", "少女", "thiếu nữ", "โชโจ", "shoujo",
            "shoujo", "σότζο", "שוג'ו", "shoujo", "šódžo",
        ),
        "Josei" to listOf(
            "josei", "josei", "josei", "josei", "josei", "josei", "josei", "josei",
            "josei", "josei", "josei", "josei", "josei", "джьосей", "дзёсей", "جوسي",
            "جوسي", "जोसेई", "女性", "여성", "女性", "phụ nữ", "โจเซ", "josei", "josei",
            "τζοσέι", "ג'וסיי", "josei", "džosei",
        ),
        "Parody" to listOf(
            "parody", "parodi", "parodia", "paródia", "parodia", "parodie", "parodie",
            "parodia", "parodie", "parodi", "parodia", "пародия", "пародія", "محاكاة ساخرة",
            "سخرية", "پارودی", "पैरोडी", "パロディ", "패러디", "恶搞", "惡搞", "nhại",
            "ล้อเลียน", "parodi", "parodie", "παρωδία", "פרודיה", "paródia", "parodie",
            "satire",
        ),
        "Vampire" to listOf(
            "vampire", "vampires", "vampir", "vampiro", "vampiro", "vampiro", "vampire",
            "vampir", "wampir", "vampier", "vampyr", "vampyyri", "вампир", "вампір",
            "مصاص دماء", "مصاصي دماء", "خون‌آشام", "वैम्पायर", "ヴァンパイア", "吸血鬼",
            "뱀파이어", "吸血鬼", "吸血鬼", "ma cà rồng", "แวมไพร์", "vampir", "vampir",
            "βρικόλακας", "ערפד", "vámpír", "upír",
        ),
        "Demons" to listOf(
            "demons", "demon", "iblis", "demonios", "demônios", "demoni", "démons",
            "dämonen", "demony", "demonen", "demoner", "demonit", "демоны", "демони",
            "شياطين", "شيطان", "شیاطین", "राक्षस", "悪魔", "마족", "恶魔", "惡魔",
            "ác quỷ", "ปีศาจ", "iblis", "demoni", "δαίμονες", "שדים", "démonok",
            "démoni", "devils",
        ),
        "Magic" to listOf(
            "magic", "büyü", "magia", "magia", "magia", "magie", "magie", "magia",
            "magie", "magi", "taika", "магия", "магія", "سحر", "جادو", "जादू", "魔法",
            "마법", "魔法", "魔法", "phép thuật", "เวทมนตร์", "sihir", "magie",
            "μαγεία", "קסם", "varázslat", "kouzla", "sorcery", "witchcraft", "ساحر",
        ),
        "Police" to listOf(
            "police", "polis", "policía", "polícia", "polizia", "police", "polizei",
            "policja", "politie", "polis", "poliisi", "полиция", "поліція", "شرطة",
            "پلیس", "पुलिस", "警察", "경찰", "警察", "警察", "cảnh sát", "ตำรวจ",
            "polisi", "poliție", "αστυνομία", "משטרה", "rendőrség", "policie",
            "detective", "محقق",
        ),
        "Samurai" to listOf(
            "samurai", "samuray", "samurái", "samurai", "samurai", "samouraï",
            "samurai", "samuraj", "samoerai", "samuraj", "samurai", "самурай",
            "самурай", "ساموراي", "سامورایی", "समुराई", "侍", "사무라이", "武士", "武士",
            "samurai", "ซามูไร", "samurai", "samurai", "σαμουράι", "סמוראי", "szamuráj",
            "samuraj",
        ),
        "Space" to listOf(
            "space", "uzay", "espacio", "espaço", "spazio", "espace", "weltraum",
            "kosmos", "ruimte", "rymd", "avaruus", "космос", "космос", "فضاء", "فضا",
            "अंतरिक्ष", "宇宙", "우주", "太空", "宇宙", "vũ trụ", "อวกาศ", "luar angkasa",
            "spațiu", "διάστημα", "חלל", "űr", "vesmír", "galaxy", "مجرة",
        ),
        "Dementia" to listOf(
            "dementia", "demans", "demencia", "demência", "demenza", "démence",
            "demenz", "demencja", "dementie", "demens", "dementia", "слабоумие",
            "деменція", "خرف", "زوال عقل", "मनोभ्रंश", "認知症", "치매", "痴呆", "癡呆",
            "sa sút trí tuệ", "สมองเสื่อม", "demensia", "demență", "άνοια", "דמנציה",
            "demencia", "demence", "madness", "جنون",
        ),
        "Yaoi" to listOf(
            "yaoi", "boys love", "bl", "yaoi", "yaoi", "yaoi", "yaoi", "yaoi",
            "yaoi", "yaoi", "яой", "яой", "ياوي", "یائویی", "याओई", "やおい",
            "야오이", "耽美", "đam mỹ", "ยาโออิ", "yaoi", "yaoi", "γιάοι",
            "יאוי", "yaoi", "yaoi",
        ),
        "Yuri" to listOf(
            "yuri", "girls love", "gl", "yuri", "yuri", "yuri", "yuri", "yuri",
            "yuri", "yuri", "юри", "юрі", "يوري", "یوری", "यूरी", "百合",
            "유리", "百合", "bách hợp", "ยูริ", "yuri", "yuri", "γιούρι",
            "יורי", "yuri", "yuri",
        ),
        "Shounen Ai" to listOf(
            "shounen ai", "shonen ai", "shōnen ai", "shounen ai", "shounen ai",
            "shounen ai", "shounen ai", "shounen ai", "shounen ai", "shounen ai",
            "сёнэн-ай", "сьонен-ай", "شونين آي", "شونن آی", "शोनेन आई", "少年愛",
            "소년애", "少年爱", "shounen ai", "โชเน็นไอ", "shounen ai",
            "shounen ai", "σόνεν άι", "שונן איי", "shounen ai", "šónen ai",
        ),
        "Shoujo Ai" to listOf(
            "shoujo ai", "shojo ai", "shōjo ai", "shoujo ai", "shoujo ai",
            "shoujo ai", "shoujo ai", "shoujo ai", "shoujo ai", "shoujo ai",
            "сёдзё-ай", "сьодзьо-ай", "شوجو آي", "شوجو آی", "शोजो आई", "少女愛",
            "소녀애", "少女爱", "shoujo ai", "โชโจไอ", "shoujo ai",
            "shoujo ai", "σότζο άι", "שוג'ו איי", "shoujo ai", "šódžo ai",
        ),
    )

    /**
     * The genre's name in a source language, for the text-search
     * fallback when no genre filter speaks the genre: searching
     * "رومانسي" on an Arabic source finds titles, searching the
     * English "Romance" usually finds nothing. Only names that
     * differ from the canonical English are listed; anything else
     * falls back to a same-script synonym, then to canonical.
     */
    private val langSynonyms: Map<String, Map<String, String>> = mapOf(
        "Action" to mapOf(
            "ar" to "أكشن", "es" to "Acción", "pt" to "Ação", "tr" to "Aksiyon",
            "id" to "Aksi", "vi" to "Hành động", "it" to "Azione", "pl" to "Akcja",
            "nl" to "Actie", "ro" to "Acțiune", "ru" to "Экшен", "uk" to "Екшн",
            "ja" to "アクション", "ko" to "액션", "zh" to "动作", "th" to "แอ็คชั่น",
            "fa" to "اکشن", "hi" to "एक्शन", "el" to "Δράση", "he" to "פעולה",
        ),
        "Adventure" to mapOf(
            "ar" to "مغامرة", "es" to "Aventura", "pt" to "Aventura", "fr" to "Aventure",
            "de" to "Abenteuer", "tr" to "Macera", "id" to "Petualangan",
            "vi" to "Phiêu lưu", "it" to "Avventura", "pl" to "Przygoda",
            "nl" to "Avontuur", "ro" to "Aventură", "ru" to "Приключения",
            "uk" to "Пригоди", "ja" to "冒険", "ko" to "모험", "zh" to "冒险",
            "th" to "ผจญภัย", "fa" to "ماجراجویی", "hi" to "साहसिक",
            "el" to "Περιπέτεια", "he" to "הרפתקה",
        ),
        "Comedy" to mapOf(
            "ar" to "كوميديا", "es" to "Comedia", "pt" to "Comédia", "fr" to "Comédie",
            "de" to "Komödie", "tr" to "Komedi", "id" to "Komedi", "vi" to "Hài hước",
            "it" to "Commedia", "pl" to "Komedia", "nl" to "Komedie", "ro" to "Comedie",
            "ru" to "Комедия", "uk" to "Комедія", "ja" to "コメディ", "ko" to "코미디",
            "zh" to "喜剧", "th" to "ตลก", "fa" to "کمدی", "hi" to "कॉमेडी",
            "el" to "Κωμωδία", "he" to "קומדיה",
        ),
        "Drama" to mapOf(
            "ar" to "دراما", "fr" to "Drame", "tr" to "Dram", "vi" to "Chính kịch",
            "it" to "Dramma", "pl" to "Dramat", "ro" to "Dramă", "ru" to "Драма",
            "uk" to "Драма", "ja" to "ドラマ", "ko" to "드라마", "zh" to "剧情",
            "th" to "ดราม่า", "fa" to "درام", "hi" to "ड्रामा", "el" to "Δράμα",
            "he" to "דרמה",
        ),
        "Ecchi" to mapOf(
            "ar" to "إيتشي", "ru" to "Этти", "uk" to "Етті", "ja" to "エッチ",
            "ko" to "에치", "zh" to "擦边", "th" to "เอจจิ", "fa" to "اچی",
            "hi" to "एचि",
        ),
        "Fantasy" to mapOf(
            "ar" to "فانتازيا", "es" to "Fantasía", "pt" to "Fantasia",
            "fr" to "Fantastique", "tr" to "Fantezi", "id" to "Fantasi",
            "vi" to "Kỳ ảo", "ru" to "Фэнтези", "uk" to "Фентезі",
            "ja" to "ファンタジー", "ko" to "판타지", "zh" to "奇幻",
            "th" to "แฟนตาซี", "fa" to "فانتزی", "hi" to "फैंटेसी",
            "el" to "Φαντασία", "he" to "פנטזיה",
        ),
        "Horror" to mapOf(
            "ar" to "رعب", "es" to "Terror", "pt" to "Terror", "fr" to "Horreur",
            "tr" to "Korku", "id" to "Horor", "vi" to "Kinh dị", "ro" to "Groază",
            "ru" to "Ужасы", "uk" to "Жахи", "ja" to "ホラー", "ko" to "공포",
            "zh" to "恐怖", "th" to "สยองขวัญ", "fa" to "ترسناک", "hi" to "हॉरर",
            "el" to "Τρόμος", "he" to "אימה",
        ),
        "Mahou Shoujo" to mapOf(
            "ar" to "فتيات ساحرات",
            "ru" to "Махо-сёдзё",
            "ja" to "魔法少女",
            "ko" to "마법소녀",
            "zh" to "魔法少女",
            "th" to "สาวน้อยเวทมนตร์",
        ),
        "Mecha" to mapOf(
            "ar" to "ميكا", "tr" to "Meka", "ru" to "Меха", "ja" to "メカ",
            "ko" to "메카", "zh" to "机甲", "th" to "หุ่นยนต์", "fa" to "مکا",
            "hi" to "मेका",
        ),
        "Music" to mapOf(
            "ar" to "موسيقى", "es" to "Música", "pt" to "Música", "fr" to "Musique",
            "de" to "Musik", "tr" to "Müzik", "id" to "Musik", "vi" to "Âm nhạc",
            "it" to "Musica", "pl" to "Muzyka", "nl" to "Muziek", "ro" to "Muzică",
            "ru" to "Музыка", "uk" to "Музика", "ja" to "音楽", "ko" to "음악",
            "zh" to "音乐", "th" to "ดนตรี", "fa" to "موسیقی", "hi" to "संगीत",
            "el" to "Μουσική", "he" to "מוזיקה",
        ),
        "Mystery" to mapOf(
            "ar" to "غموض", "es" to "Misterio", "pt" to "Mistério", "fr" to "Mystère",
            "de" to "Mysterium", "tr" to "Gizem", "id" to "Misteri", "vi" to "Bí ẩn",
            "it" to "Mistero", "pl" to "Tajemnica", "nl" to "Mysterie",
            "ro" to "Mister", "ru" to "Мистика", "uk" to "Містика",
            "ja" to "ミステリー", "ko" to "미스터리", "zh" to "悬疑",
            "th" to "ลึกลับ", "fa" to "معمایی", "hi" to "रहस्य", "el" to "Μυστήριο",
            "he" to "מסתורין",
        ),
        "Psychological" to mapOf(
            "ar" to "نفسي", "es" to "Psicológico", "pt" to "Psicológico",
            "fr" to "Psychologique", "de" to "Psychologisch", "tr" to "Psikolojik",
            "id" to "Psikologis", "vi" to "Tâm lý", "it" to "Psicologico",
            "pl" to "Psychologiczny", "nl" to "Psychologisch", "ro" to "Psihologic",
            "ru" to "Психологический", "uk" to "Психологічний", "ja" to "心理",
            "ko" to "심리", "zh" to "心理", "th" to "จิตวิทยา", "fa" to "روانشناختی",
            "hi" to "मनोवैज्ञानिक", "el" to "Ψυχολογικό", "he" to "פסיכולוגי",
        ),
        "Romance" to mapOf(
            "ar" to "رومانسي", "de" to "Romanze", "tr" to "Romantik",
            "id" to "Romansa", "vi" to "Lãng mạn", "it" to "Romantico",
            "pl" to "Romans", "nl" to "Romantiek", "ro" to "Romantic",
            "ru" to "Романтика", "uk" to "Романтика", "ja" to "恋愛",
            "ko" to "로맨스", "zh" to "爱情", "th" to "โรแมนติก", "fa" to "عاشقانه",
            "hi" to "रोमांस", "el" to "Ρομαντικό", "he" to "רומנטיקה",
        ),
        "Sci-Fi" to mapOf(
            "ar" to "خيال علمي", "es" to "Ciencia ficción", "pt" to "Ficção científica",
            "fr" to "Science-fiction", "de" to "Science Fiction", "tr" to "Bilim kurgu",
            "id" to "Fiksi ilmiah", "vi" to "Khoa học viễn tưởng",
            "it" to "Fantascienza", "pl" to "Science fiction", "nl" to "Sciencefiction",
            "ro" to "SF", "ru" to "Фантастика", "uk" to "Фантастика",
            "ja" to "SF", "ko" to "SF", "zh" to "科幻", "th" to "ไซไฟ",
            "fa" to "علمی تخیلی", "hi" to "विज्ञान कथा", "el" to "Επιστημονική φαντασία",
            "he" to "מדע בדיוני",
        ),
        "Slice of Life" to mapOf(
            "ar" to "شريحة من الحياة", "es" to "Recuentos de la vida",
            "fr" to "Tranche de vie", "tr" to "Günlük yaşam", "vi" to "Đời thường",
            "pl" to "Okruchy życia", "ro" to "Felie de viață",
            "ru" to "Повседневность", "uk" to "Повсякденність", "ja" to "日常",
            "ko" to "일상", "zh" to "日常", "th" to "ชีวิตประจำวัน",
            "fa" to "برشی از زندگی", "hi" to "स्लाइस ऑफ लाइफ",
            "el" to "Καθημερινότητα", "he" to "חיי יום יום",
        ),
        "Sports" to mapOf(
            "ar" to "رياضة", "es" to "Deportes", "pt" to "Esporte", "fr" to "Sport",
            "de" to "Sport", "tr" to "Spor", "id" to "Olahraga", "vi" to "Thể thao",
            "it" to "Sport", "pl" to "Sport", "nl" to "Sport", "ro" to "Sport",
            "ru" to "Спорт", "uk" to "Спорт", "ja" to "スポーツ", "ko" to "스포츠",
            "zh" to "运动", "th" to "กีฬา", "fa" to "ورزشی", "hi" to "खेल",
            "el" to "Αθλητικό", "he" to "ספורט",
        ),
        "Supernatural" to mapOf(
            "ar" to "خارق للطبيعة", "es" to "Sobrenatural", "pt" to "Sobrenatural",
            "fr" to "Surnaturel", "de" to "Übernatürlich", "tr" to "Doğaüstü",
            "vi" to "Siêu nhiên", "it" to "Soprannaturale", "pl" to "Nadprzyrodzone",
            "nl" to "Bovennatuurlijk", "ro" to "Supranatural",
            "ru" to "Сверхъестественное", "uk" to "Надприродне", "ja" to "超常",
            "ko" to "초자연", "zh" to "超自然", "th" to "เหนือธรรมชาติ",
            "fa" to "ماورایی", "hi" to "अलौकिक", "el" to "Υπερφυσικό",
            "he" to "על טבעי",
        ),
        "Thriller" to mapOf(
            "ar" to "إثارة", "es" to "Suspenso", "pt" to "Suspense", "tr" to "Gerilim",
            "vi" to "Giật gân", "ru" to "Триллер", "uk" to "Трилер",
            "ja" to "スリラー", "ko" to "스릴러", "zh" to "惊悚", "th" to "ระทึกขวัญ",
            "fa" to "هیجانی", "hi" to "थ्रिलर", "el" to "Θρίλερ", "he" to "מותחן",
        ),
        "Martial Arts" to mapOf(
            "ar" to "فنون قتالية", "es" to "Artes marciales", "pt" to "Artes marciais",
            "fr" to "Arts martiaux", "de" to "Kampfsport", "tr" to "Dövüş sanatları",
            "id" to "Seni bela diri", "vi" to "Võ thuật", "it" to "Arti marziali",
            "pl" to "Sztuki walki", "nl" to "Vechtsport", "ro" to "Arte marțiale",
            "ru" to "Боевые искусства", "uk" to "Бойові мистецтва", "ja" to "武術",
            "ko" to "무술", "zh" to "武术", "th" to "ศิลปะการต่อสู้",
            "fa" to "فنون رزمی", "hi" to "मार्शल आर्ट", "el" to "Πολεμικές τέχνες",
            "he" to "אמנויות לחימה",
        ),
        "Isekai" to mapOf(
            "ar" to "إيسيكاي", "vi" to "Thế giới khác", "ru" to "Исэкай",
            "uk" to "Ісекай", "ja" to "異世界", "ko" to "이세계", "zh" to "异世界",
            "th" to "ต่างโลก", "fa" to "ایسکای", "hi" to "इसेकाई",
        ),
        "Historical" to mapOf(
            "ar" to "تاريخي", "es" to "Histórico", "pt" to "Histórico",
            "fr" to "Historique", "de" to "Historisch", "tr" to "Tarihi",
            "id" to "Sejarah", "vi" to "Lịch sử", "it" to "Storico",
            "pl" to "Historyczny", "nl" to "Historisch", "ro" to "Istoric",
            "ru" to "Исторический", "uk" to "Історичний", "ja" to "歴史",
            "ko" to "역사", "zh" to "历史", "th" to "ประวัติศาสตร์", "fa" to "تاریخی",
            "hi" to "ऐतिहासिक", "el" to "Ιστορικό", "he" to "היסטורי",
        ),
        "Harem" to mapOf(
            "ar" to "حريم", "es" to "Harém", "pt" to "Harém", "vi" to "Hậu cung",
            "ru" to "Гарем", "uk" to "Гарем", "ja" to "ハーレム", "ko" to "하렘",
            "zh" to "后宫", "th" to "ฮาเร็ม", "fa" to "حرمسرا", "hi" to "हरम",
            "el" to "Χαρέμι", "he" to "הרמון",
        ),
        "School Life" to mapOf(
            "ar" to "حياة مدرسية", "es" to "Vida escolar", "pt" to "Vida escolar",
            "fr" to "Vie scolaire", "de" to "Schulleben", "tr" to "Okul hayatı",
            "id" to "Kehidupan sekolah", "vi" to "Học đường", "it" to "Vita scolastica",
            "pl" to "Życie szkolne", "nl" to "Schoolleven", "ro" to "Viață școlară",
            "ru" to "Школьная жизнь", "uk" to "Шкільне життя", "ja" to "学園",
            "ko" to "학원", "zh" to "校园", "th" to "โรงเรียน", "fa" to "زندگی مدرسه‌ای",
            "hi" to "स्कूल जीवन", "el" to "Σχολική ζωή", "he" to "חיי בית ספר",
        ),
        "Game" to mapOf(
            "ar" to "لعبة", "es" to "Juego", "pt" to "Jogo", "fr" to "Jeu",
            "de" to "Spiel", "tr" to "Oyun", "id" to "Permainan", "vi" to "Trò chơi",
            "it" to "Gioco", "pl" to "Gra", "nl" to "Spel", "ro" to "Joc",
            "ru" to "Игра", "uk" to "Гра", "ja" to "ゲーム", "ko" to "게임",
            "zh" to "游戏", "th" to "เกม", "fa" to "بازی", "hi" to "खेल",
            "el" to "Παιχνίδι", "he" to "משחק",
        ),
        "Military" to mapOf(
            "ar" to "عسكري", "es" to "Militar", "pt" to "Militar", "fr" to "Militaire",
            "de" to "Militär", "tr" to "Askeri", "id" to "Militer", "vi" to "Quân sự",
            "it" to "Militare", "pl" to "Wojskowy", "nl" to "Militair",
            "ro" to "Militar", "ru" to "Военный", "uk" to "Військовий",
            "ja" to "ミリタリー", "ko" to "군사", "zh" to "军事", "th" to "ทหาร",
            "fa" to "نظامی", "hi" to "सैन्य", "el" to "Στρατιωτικό", "he" to "צבאי",
        ),
        "Super Power" to mapOf(
            "ar" to "قوى خارقة", "es" to "Superpoder", "pt" to "Superpoder",
            "fr" to "Super-pouvoir", "de" to "Superkraft", "tr" to "Süper güç",
            "id" to "Kekuatan super", "vi" to "Siêu năng lực", "it" to "Superpoteri",
            "pl" to "Supermoce", "nl" to "Superkracht", "ro" to "Superputere",
            "ru" to "Сверхспособности", "uk" to "Суперсила", "ja" to "超能力",
            "ko" to "초능력", "zh" to "超能力", "th" to "พลังพิเศษ",
            "fa" to "قدرت فوق‌العاده", "hi" to "सुपर पावर", "el" to "Υπερδύναμη",
            "he" to "כוח על",
        ),
        "Shounen" to mapOf(
            "ar" to "شونين",
            "ru" to "Сёнен",
            "uk" to "Сьонен",
            "ja" to "少年",
            "ko" to "소년",
            "zh" to "少年",
            "th" to "โชเน็น",
            "hi" to "शोनेन",
        ),
        "Seinen" to mapOf(
            "ar" to "سينين",
            "ru" to "Сейнен",
            "uk" to "Сейнен",
            "ja" to "青年",
            "ko" to "청년",
            "zh" to "青年",
            "th" to "เซเน็น",
            "hi" to "सेनेन",
        ),
        "Shoujo" to mapOf(
            "ar" to "شوجو",
            "ru" to "Сёдзё",
            "uk" to "Сьодзьо",
            "ja" to "少女",
            "ko" to "소녀",
            "zh" to "少女",
            "th" to "โชโจ",
            "hi" to "शोजो",
        ),
        "Josei" to mapOf(
            "ar" to "جوسي",
            "ru" to "Дзёсей",
            "uk" to "Джьосей",
            "ja" to "女性",
            "ko" to "여성",
            "zh" to "女性",
            "th" to "โจเซ",
            "hi" to "जोसेई",
        ),
        "Parody" to mapOf(
            "ar" to "محاكاة ساخرة", "es" to "Parodia", "pt" to "Paródia",
            "fr" to "Parodie", "de" to "Parodie", "tr" to "Parodi", "id" to "Parodi",
            "vi" to "Nhại", "it" to "Parodia", "pl" to "Parodia", "nl" to "Parodie",
            "ro" to "Parodie", "ru" to "Пародия", "uk" to "Пародія",
            "ja" to "パロディ", "ko" to "패러디", "zh" to "恶搞", "th" to "ล้อเลียน",
            "fa" to "پارودی", "hi" to "पैरोडी", "el" to "Παρωδία", "he" to "פרודיה",
        ),
        "Vampire" to mapOf(
            "ar" to "مصاص دماء", "es" to "Vampiro", "pt" to "Vampiro", "de" to "Vampir",
            "tr" to "Vampir", "id" to "Vampir", "vi" to "Ma cà rồng", "it" to "Vampiro",
            "pl" to "Wampir", "nl" to "Vampier", "ro" to "Vampir", "ru" to "Вампир",
            "uk" to "Вампір", "ja" to "ヴァンパイア", "ko" to "뱀파이어",
            "zh" to "吸血鬼", "th" to "แวมไพร์", "fa" to "خون‌آشام", "hi" to "वैम्पायर",
            "el" to "Βρικόλακας", "he" to "ערפד",
        ),
        "Demons" to mapOf(
            "ar" to "شياطين", "es" to "Demonios", "pt" to "Demônios", "fr" to "Démons",
            "de" to "Dämonen", "tr" to "İblis", "id" to "Iblis", "vi" to "Ác quỷ",
            "it" to "Demoni", "pl" to "Demony", "nl" to "Demonen", "ro" to "Demoni",
            "ru" to "Демоны", "uk" to "Демони", "ja" to "悪魔", "ko" to "마족",
            "zh" to "恶魔", "th" to "ปีศาจ", "fa" to "شیاطین", "hi" to "राक्षस",
            "el" to "Δαίμονες", "he" to "שדים",
        ),
        "Magic" to mapOf(
            "ar" to "سحر", "es" to "Magia", "pt" to "Magia", "fr" to "Magie",
            "de" to "Magie", "tr" to "Büyü", "id" to "Sihir", "vi" to "Phép thuật",
            "it" to "Magia", "pl" to "Magia", "nl" to "Magie", "ro" to "Magie",
            "ru" to "Магия", "uk" to "Магія", "ja" to "魔法", "ko" to "마법",
            "zh" to "魔法", "th" to "เวทมนตร์", "fa" to "جادو", "hi" to "जादू",
            "el" to "Μαγεία", "he" to "קסם",
        ),
        "Police" to mapOf(
            "ar" to "شرطة", "es" to "Policía", "pt" to "Polícia", "de" to "Polizei",
            "tr" to "Polis", "id" to "Polisi", "vi" to "Cảnh sát", "it" to "Polizia",
            "pl" to "Policja", "nl" to "Politie", "ro" to "Poliție", "ru" to "Полиция",
            "uk" to "Поліція", "ja" to "警察", "ko" to "경찰", "zh" to "警察",
            "th" to "ตำรวจ", "fa" to "پلیس", "hi" to "पुलिस", "el" to "Αστυνομία",
            "he" to "משטרה",
        ),
        "Samurai" to mapOf(
            "ar" to "ساموراي", "es" to "Samurái", "fr" to "Samouraï", "tr" to "Samuray",
            "pl" to "Samuraj", "ru" to "Самурай", "uk" to "Самурай", "ja" to "侍",
            "ko" to "사무라이", "zh" to "武士", "th" to "ซามูไร", "fa" to "سامورایی",
            "hi" to "समुराई", "el" to "Σαμουράι", "he" to "סמוראי",
        ),
        "Space" to mapOf(
            "ar" to "فضاء", "es" to "Espacio", "pt" to "Espaço", "fr" to "Espace",
            "de" to "Weltraum", "tr" to "Uzay", "id" to "Luar angkasa", "vi" to "Vũ trụ",
            "it" to "Spazio", "pl" to "Kosmos", "nl" to "Ruimte", "ro" to "Spațiu",
            "ru" to "Космос", "uk" to "Космос", "ja" to "宇宙", "ko" to "우주",
            "zh" to "太空", "th" to "อวกาศ", "fa" to "فضا", "hi" to "अंतरिक्ष",
            "el" to "Διάστημα", "he" to "חלל",
        ),
        "Dementia" to mapOf(
            "ar" to "خرف", "es" to "Demencia", "pt" to "Demência", "fr" to "Démence",
            "de" to "Demenz", "tr" to "Demans", "id" to "Demensia",
            "vi" to "Sa sút trí tuệ", "it" to "Demenza", "pl" to "Demencja",
            "nl" to "Dementie", "ro" to "Demență", "ru" to "Слабоумие",
            "uk" to "Деменція", "ja" to "認知症", "ko" to "치매", "zh" to "痴呆",
            "th" to "สมองเสื่อม", "fa" to "زوال عقل", "hi" to "मनोभ्रंश",
            "el" to "Άνοια", "he" to "דמנציה",
        ),
        "Yaoi" to mapOf(
            "ar" to "ياوي", "vi" to "Đam mỹ", "ru" to "Яой", "uk" to "Яой",
            "ja" to "やおい", "ko" to "야오이", "zh" to "耽美", "th" to "ยาโออิ",
            "fa" to "یائویی",
        ),
        "Yuri" to mapOf(
            "ar" to "يوري", "vi" to "Bách hợp", "ru" to "Юри", "uk" to "Юрі",
            "ja" to "百合", "ko" to "유리", "zh" to "百合", "th" to "ยูริ",
            "fa" to "یوری",
        ),
        "Shounen Ai" to mapOf(
            "ar" to "شونين آي",
            "ru" to "Сёнэн-ай",
            "uk" to "Сьонен-ай",
            "ja" to "少年愛",
            "ko" to "소년애",
            "zh" to "少年爱",
            "th" to "โชเน็นไอ",
        ),
        "Shoujo Ai" to mapOf(
            "ar" to "شوجو آي",
            "ru" to "Сёдзё-ай",
            "uk" to "Сьодзьо-ай",
            "ja" to "少女愛",
            "ko" to "소녀애",
            "zh" to "少女爱",
            "th" to "โชโจไอ",
        ),
    )

    private val canonicalBySynonym: Map<String, String> = buildMap {
        canonical.forEach { put(normalize(it), it) }
        synonyms.forEach { (genre, names) ->
            names.forEach { put(normalize(it), genre) }
        }
    }

    /**
     * Synonyms keyed by their sorted tokens, so a compound genre
     * matches as a phrase whatever order its words arrive in
     * ("طبيعة خارقة" still finds Supernatural).
     */
    private val canonicalBySortedTokens: Map<String, String> = buildMap {
        canonical.forEach { put(sortedTokenKey(normalize(it)), it) }
        synonyms.forEach { (genre, names) ->
            names.forEach { put(sortedTokenKey(normalize(it)), genre) }
        }
    }

    /** Every known name of each canonical genre, normalized, for phrase matching. */
    private val namesByCanonical: Map<String, List<String>> = buildMap {
        canonical.forEach { genre ->
            put(genre, (listOf(genre) + synonyms[genre].orEmpty()).map { normalize(it) })
        }
    }

    private fun sortedTokenKey(normalized: String): String {
        return normalized.split(' ').filter { it.isNotEmpty() }.sorted().joinToString(" ")
    }

    /**
     * Filter names that mark a source filter as its genre filter, in
     * the languages sources actually use. Matching is by containment on
     * the normalized filter name.
     */
    private val genreFilterNameHints: List<String> = listOf(
        "genre", "genres", "category", "categories", "tag", "tags",
        "theme", "themes",
        "تصنيف", "التصنيف", "التصنيفات", "فئة", "نوع", "الأنواع",
        "género", "genero", "categoría", "categoria", "catégorie",
        "kategorie", "gatunek", "жанр", "ジャンル", "장르", "类型", "分類", "分类",
        "thể loại", "ประเภท", "دسته", "صنف", "श्रेणी", "kategória", "kategorie",
        "categorie", "kategoria", "kategori", "kategori", "luokka", "kategori",
    ).map { normalize(it) }

    /**
     * Filter-name token sets that mark a FORMAT filter (manga vs
     * manhwa, movie vs series), never a genre filter. A bare "نوع"
     * or "category" hint must not claim these: "نوع العمل" is a
     * format filter even though "نوع" alone can name a genre
     * filter. Token sets match when every token is present.
     */
    private val formatFilterNameHints: List<List<String>> = listOf(
        listOf("format"),
        listOf("formats"),
        listOf("type"),
        listOf("types"),
        listOf("نوع", "عمل"),
        listOf("نوع", "أعمال"),
        listOf("نوع", "محتوى"),
        listOf("نوع", "قصة"),
        // Plural spellings of the same format names: without
        // these, "أنواع العمل" tokenizes to أنواع + عمل, slips
        // past the singular hint, and the genre hint on أنواع
        // claims the format filter as a genre filter.
        listOf("أنواع", "عمل"),
        listOf("أنواع", "أعمال"),
        listOf("أنواع", "محتوى"),
        listOf("أنواع", "قصة"),
        listOf("tipo"),
        listOf("formato"),
        listOf("тип"),
        listOf("формат"),
        listOf("形式"),
        listOf("タイプ"),
        listOf("형식"),
        listOf("định", "dạng"),
        listOf("รูปแบบ"),
        listOf("jenis", "karya"),
    ).map { hint -> hint.map { normalize(it) } }

    /**
     * Lowercases, strips accents and punctuation, folds Arabic
     * letters the same way title matching does (ة→ه, ى→ي, hamza
     * forms إ/أ/آ→ا, ؤ→و, ئ→ي, and the definite article ال), and
     * collapses separators, so "Sci-Fi", "sci fi" and "SCI_FI"
     * compare equal, and "خارق الطبيعة" compares equal to
     * "خارق للطبيعة".
     */
    fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        val stripped = decomposed.replace(Regex("\\p{Mn}+"), "")
        val folded = buildString {
            for (char in stripped) {
                when (char) {
                    // Tatweel (kashida) is pure decoration: "أكشــن"
                    // and "أكشن" are the same genre.
                    'ـ' -> Unit

                    'ة' -> append('ه')

                    'ى' -> append('ي')

                    'إ', 'أ', 'آ' -> append('ا')

                    'ؤ' -> append('و')

                    'ئ' -> append('ي')

                    else -> append(char)
                }
            }
        }
        return folded
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .split(' ')
            .filter { it.isNotEmpty() && it != "ال" }
            .map { token ->
                // Drop the Arabic definite-article prefix so "الطبيعة"
                // and "طبيعة" match; both sides normalize identically.
                if (token.length > 3 && token.startsWith("ال")) {
                    token.removePrefix("ال")
                } else {
                    token
                }
            }
            .joinToString(" ")
    }

    /**
     * Canonical AniList name for [value], or null when unknown.
     * Compound names match as phrases in any word order.
     */
    fun canonicalOrNull(value: String): String? {
        val normalized = normalize(value)
        canonicalBySynonym[normalized]?.let { return it }
        canonicalBySortedTokens[sortedTokenKey(normalized)]?.let { return it }
        // Combined labels resolve by their first known part.
        return value
            .split(Regex("[,/،&+|·]"))
            .firstNotNullOfOrNull { part ->
                val partNormalized = normalize(part)
                canonicalBySynonym[partNormalized]
                    ?: canonicalBySortedTokens[sortedTokenKey(partNormalized)]
            }
    }

    /**
     * Canonical name for [value]; unknown genres keep their own
     * spelling so they can still be shown and matched literally.
     */
    fun canonicalize(value: String): String = canonicalOrNull(value) ?: value.trim()

    /**
     * Identity key for genre comparisons: the canonical genre
     * when the spelling is a known synonym ("رومانسي" and
     * "Romance" share one key), the normalized spelling
     * otherwise. Dedupe, claim counting, and chip membership
     * key on this, so synonym spellings of one genre never
     * render as two chips or count as two enforced genres.
     */
    fun genreKey(value: String): String = canonicalOrNull(value) ?: normalize(value)

    /** The individual genre names inside a possibly combined label. */
    fun genreParts(value: String): List<String> {
        return value
            .split(Regex("[,/،&+|·]"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    /**
     * Identity key for one genre OPTION: the sorted set of its
     * parts' genre keys. A combined option ("Action, Adventure")
     * keys differently from the plain "Action" option, so dedupe
     * keeps both chips and a claim for one never highlights the
     * other; a single-part option keys exactly as [genreKey].
     */
    fun genreOptionKey(value: String): String {
        return genreParts(value)
            .map { genreKey(it) }
            .distinct()
            .sorted()
            .joinToString("|")
    }

    /**
     * Option names that mean "no genre" ("All" and its kin).
     * Sentinels never speak as genres and never defeat a format
     * reading: a "Category" filter offering [All, Manga, Manhwa]
     * is a format filter, because its only real options name
     * formats.
     */
    private val sentinelOptionNames: Set<String> = setOf(
        "all", "any", "none", "default", "all genres", "genre", "genres",
        "select", "choose", "select genre", "select a genre",
        "choose genre", "choose a genre", "pick a genre",
        "todos", "todas", "tout", "tous", "alle", "tutti", "wszystkie",
        "все", "все жанры", "الكل", "الجميع", "كل الأنواع",
        "اختر النوع", "اختر نوعا", "حدد النوع",
        "全部", "すべて", "전체", "ทั้งหมด", "semua", "tất cả", "hepsi",
    ).map { normalize(it) }.toSet()

    /** True when [value] names "no genre" rather than a genre. */
    fun isSentinelOptionName(value: String): Boolean {
        val normalized = normalize(value)
        return normalized.isEmpty() || normalized in sentinelOptionNames
    }

    /**
     * Option names that are known NOT to be genres: format names
     * (manga/manhwa/movie…) and publication-status names
     * (completed/ongoing…). A status child inside a genre-named
     * group ("Tags" [Action, Completed]) is enforced by the
     * results, but it is not a genre: it never enters the genre
     * claim, and genre clearing (chip taps, the unfiltered sheet
     * seed) leaves it exactly as the source defaulted it.
     */
    private val nonGenreOptionNames: Set<String> = setOf(
        "completed", "complete", "ongoing", "publishing", "hiatus",
        "cancelled", "canceled", "dropped", "finished", "upcoming",
        "releasing", "not yet released", "in progress", "ended",
        "completado", "en curso", "concluído", "terminé", "en cours",
        "abgeschlossen", "laufend", "завершено", "выходит", "онгоинг",
        "مكتمل", "مستمر", "متوقف", "قيد النشر", "完結", "連載中",
        "완결", "연재중", "已完结", "连载中", "tamamlandı", "devam ediyor",
    ).map { normalize(it) }.toSet()

    /** True when one part of an option name is known non-genre vocabulary. */
    fun isNonGenreOptionPart(part: String): Boolean {
        val normalized = normalize(part)
        return normalized in nonGenreOptionNames || normalized in formatOptionNames
    }

    /**
     * True when a source-side genre name [candidate] means the
     * genre [canonicalGenre]. The target is canonicalized first,
     * so a raw source name works as the target too: a catalogue
     * chip called "رومانسي" matches its own option, and a synonym
     * target like "Romantic" matches "Romance" options. Unknown
     * targets fall back to normalized equality (word order aside),
     * so an unknown genre still matches itself literally. Combined
     * labels are split first ("Action, Adventure", "أكشن/مغامرة"),
     * then each part matches as a whole phrase: exact normalized
     * equality, a known synonym in any word order, or a phrase
     * whose every token appears in the part (so "خارق الطبيعة"
     * matches Supernatural as a phrase, never by one split word
     * alone). A combined target ("Action, Romance") is symmetric
     * with a combined candidate: the candidate matches when it
     * matches any one of the target's parts, never only the
     * first part the target happens to list.
     */
    fun matches(candidate: String, canonicalGenre: String): Boolean {
        if (candidate.isBlank() || canonicalGenre.isBlank()) return false
        return canonicalGenre
            .split(Regex("[,/،&+|·]"))
            .any { targetPart -> matchesSingleTarget(candidate, targetPart) }
    }

    /** [matches] against one uncombined target part. */
    private fun matchesSingleTarget(candidate: String, targetRaw: String): Boolean {
        if (targetRaw.isBlank()) return false
        val target = canonicalOrNull(targetRaw)
        return candidate
            .split(Regex("[,/،&+|·]"))
            .any { part ->
                if (target != null) {
                    partMatches(normalize(part), target)
                } else {
                    val partNormalized = normalize(part)
                    val targetNormalized = normalize(targetRaw)
                    partNormalized == targetNormalized ||
                        sortedTokenKey(partNormalized) == sortedTokenKey(targetNormalized)
                }
            }
    }

    /**
     * The text to search for [genre] on a source speaking
     * [sourceLang], when no genre filter speaks the genre: the
     * genre's name in the source's language when known, a
     * same-script synonym next, and the canonical English name
     * last. Unknown genres search as themselves.
     */
    fun textQueryFor(genre: String, sourceLang: String): String {
        val canonical = canonicalOrNull(genre) ?: return genre.trim()
        val rawLang = sourceLang.trim().lowercase().substringBefore('-').substringBefore('_')
        val lang = if (rawLang == "in") "id" else rawLang
        if (lang.isBlank() || lang == "en" || lang == "all") return canonical
        langSynonyms[canonical]?.get(lang)?.let { return it }
        val ranges = scriptRangesFor(lang) ?: return canonical
        return synonyms[canonical].orEmpty().firstOrNull { name ->
            name.any { char -> ranges.any { range -> char in range } }
        } ?: canonical
    }

    /** Writing-system ranges for languages whose genre names leave Latin script. */
    private fun scriptRangesFor(lang: String): List<CharRange>? = when (lang) {
        "ar", "fa", "ur", "sdh", "ps" -> listOf('؀'..'ۿ')
        "ja" -> listOf('぀'..'ヿ', '一'..'鿿')
        "ko" -> listOf('가'..'힯')
        "zh" -> listOf('一'..'鿿')
        "ru", "uk", "bg", "sr", "be", "kk", "cv", "sah" -> listOf('Ѐ'..'ӿ')
        "th" -> listOf('฀'..'๿')
        "hi", "mr", "ne", "sa", "as", "bn" -> listOf('ऀ'..'ॿ', 'ঀ'..'৿')
        "el" -> listOf('Ͱ'..'Ͽ')
        "he" -> listOf('֐'..'׿')
        "ka" -> listOf('Ⴀ'..'ჿ')
        "km" -> listOf('ក'..'៿')
        "my" -> listOf('က'..'႟')
        "ta" -> listOf('஀'..'௿')
        "te" -> listOf('ఀ'..'౿')
        "kn" -> listOf('ಀ'..'೿')
        "ml" -> listOf('ഀ'..'ൿ')
        "am" -> listOf('ሀ'..'፿')
        else -> null
    }

    private fun partMatches(partNormalized: String, canonicalGenre: String): Boolean {
        if (partNormalized.isEmpty()) return false
        if (canonicalBySynonym[partNormalized] == canonicalGenre) return true
        if (canonicalBySortedTokens[sortedTokenKey(partNormalized)] == canonicalGenre) {
            return true
        }
        // A part that names a different genre outright ("خيال علمي"
        // is Sci-Fi) must not phrase-match a genre it merely shares
        // a word with ("خيال" is Fantasy).
        val partGenre = canonicalBySynonym[partNormalized]
            ?: canonicalBySortedTokens[sortedTokenKey(partNormalized)]
        if (partGenre != null) return false
        val partTokens = partNormalized.split(' ').filter { it.isNotEmpty() }
        val names = namesByCanonical[canonicalGenre].orEmpty()
        return names.any { name ->
            val nameTokens = name.split(' ').filter { it.isNotEmpty() }
            nameTokens.isNotEmpty() &&
                nameTokens.all { nameToken ->
                    partTokens.any { partToken -> tokensMatch(nameToken, partToken) }
                }
        }
    }

    /**
     * Token equality with a light Arabic morphology tolerance: a
     * token matches when it equals the other or one is a prefix of
     * the other ("خارق" inside "خارقه"), so gendered endings do not
     * break phrase matching. Short tokens must match exactly.
     */
    private fun tokensMatch(a: String, b: String): Boolean {
        if (a == b) return true
        if (minOf(a.length, b.length) < 3) return false
        return a.startsWith(b) || b.startsWith(a)
    }

    /** True when any of [candidates] means [canonicalGenre]. */
    fun matchesAny(candidates: List<String>?, canonicalGenre: String): Boolean {
        return candidates.orEmpty().any { matches(it, canonicalGenre) }
    }

    /**
     * True when a source filter name looks like a genre filter.
     * Both sides are normalized and compared token by token, so
     * word order and decoration do not matter ("Filter by Genre"
     * and "Genre Filter" agree) and a hint never matches inside an
     * unrelated word ("tag" inside "stage").
     */
    fun isGenreFilterName(filterName: String): Boolean {
        val normalized = normalize(filterName)
        val nameTokens = normalized.split(' ').filter { it.isNotEmpty() }
        if (nameTokens.isEmpty()) return false
        // Format filters ("Type", "نوع العمل", "Format") are never
        // genre filters, whatever hint their name also carries.
        val isFormatFilter = formatFilterNameHints.any { hint ->
            hint.isNotEmpty() &&
                hint.all { token ->
                    val cjk = token.any { char ->
                        char in '぀'..'ヿ' || char in '一'..'鿿' || char in '가'..'힯'
                    }
                    token in nameTokens || (cjk && normalized.contains(token))
                }
        }
        if (isFormatFilter) return false
        return genreFilterNameHints.any { hint ->
            val hintTokens = hint.split(' ').filter { it.isNotEmpty() }
            val tokenMatch = hintTokens.isNotEmpty() && hintTokens.all { it in nameTokens }
            // CJK names carry no word spaces, so their hints match
            // as substrings instead of tokens.
            val cjkMatch = hint.any { char ->
                char in '぀'..'ヿ' || char in '一'..'鿿' || char in '가'..'힯'
            } &&
                normalized.contains(hint)
            tokenMatch || cjkMatch
        }
    }

    /** Option names that mark a filter as a format filter, not a genre filter. */
    private val formatOptionNames: Set<String> = setOf(
        "manga", "manhwa", "manhua", "novel", "light novel", "web novel", "anime",
        "مانغا", "مانجا", "مانهوا", "مانها", "مانهوا صينية", "رواية", "ويبتون",
        "movie", "tv", "ova", "ona", "special", "series", "comic", "webtoon",
        "doujinshi", "one shot", "oneshot", "4 koma", "yonkoma",
    ).map { normalize(it) }.toSet()

    /**
     * True when every real option names a format
     * (manga/manhwa/movie…): such a filter is a format filter
     * even when its name carries a genre hint like "Category".
     * No-genre sentinels ("All", placeholders) are ignored: a
     * format filter that also offers "All" stays a format
     * filter instead of qualifying as genre-named through the
     * sentinel. A combined option ("Manga, Manhwa") reads by
     * its parts: it names formats when every non-sentinel
     * part does, so one combined format option cannot slip
     * a format filter past this reading.
     */
    fun looksLikeFormatOptions(options: List<String>): Boolean {
        val realOptions = options.filterNot { isSentinelOptionName(it) }
        return realOptions.isNotEmpty() &&
            realOptions.all { option ->
                val parts = genreParts(option).filterNot { isSentinelOptionName(it) }
                parts.isNotEmpty() && parts.all { normalize(it) in formatOptionNames }
            }
    }

    /**
     * One source filter reduced to what genre logic judges:
     * its name and its settable option names (Group
     * TriState/CheckBox children, Select values). Callers
     * extract the options from their own filter types;
     * every genre decision below reads only this shape, so
     * the catalogue, Unified search and Discover cannot
     * drift apart on what a filter offers or speaks for.
     * Extraction reads direct children only: a Group nested
     * inside a Group contributes no options here, on every
     * path alike, so a nested genre leaf stays reachable
     * only through the filter sheet — an accepted exotic
     * residual (no known source nests its genre group, and
     * recursive leaves would need a sibling-clearing scope
     * the flat paths never had to define).
     */
    data class GenreFilterShape(
        val name: String,
        val optionNames: List<String>,
    )

    /**
     * True when a filter is named as a genre filter in its
     * own language and offers settable options that are not
     * format names: such a filter speaks for every option
     * it offers, known genre or not, wherever the claim is
     * counted or the unfiltered sheet seed is built.
     */
    fun isGenreNamedFilter(filterName: String, optionNames: List<String>): Boolean {
        return isGenreFilterName(filterName) &&
            optionNames.isNotEmpty() &&
            !looksLikeFormatOptions(optionNames)
    }

    /**
     * Index of the source's genre filter: the first
     * genre-named filter, falling back to the first filter
     * offering a known genre; -1 when no filter speaks
     * genres at all. Chip options and the enforced-genre
     * reading go through this one filter by index, so a
     * second filter sharing the same option names can
     * never be mistaken for it.
     */
    fun genreFilterIndex(filters: List<GenreFilterShape>): Int {
        val named = filters.indexOfFirst { isGenreNamedFilter(it.name, it.optionNames) }
        if (named >= 0) return named
        return filters.indexOfFirst { filter ->
            filter.optionNames.any { canonicalOrNull(it) != null }
        }
    }

    /**
     * True when the filter at [index] speaks for its
     * options as genres in full: it is the source's genre
     * filter (the one the chips come from) or it is named
     * as a genre filter. Any other filter is a fallback
     * and speaks only for its known-genre parts. Claim
     * counting, chip-tap sibling clearing and the
     * unfiltered sheet seed all judge "genre-speaking"
     * through this one qualification, so clearing and
     * counting can never disagree.
     */
    fun isPrimaryOrNamedGenreFilter(index: Int, filters: List<GenreFilterShape>): Boolean {
        val shape = filters.getOrNull(index) ?: return false
        return index == genreFilterIndex(filters) ||
            isGenreNamedFilter(shape.name, shape.optionNames)
    }

    /**
     * The parts of one option name that speak as genres
     * under the [primaryOrNamed] qualification. A primary
     * or genre-named filter speaks for every part except
     * no-genre sentinels and known non-genre vocabulary (a
     * "Completed" status child is enforced by the results
     * but is not a genre). A fallback filter speaks only
     * for parts known to be genres: an unknown part of a
     * combined fallback option ("Cyberpunk" in
     * "Cyberpunk, Action") never speaks, so the option
     * claims only its canonical part.
     */
    fun speakingGenreParts(option: String, primaryOrNamed: Boolean): List<String> {
        val parts = genreParts(option).filterNot { isSentinelOptionName(it) }
        return if (primaryOrNamed) {
            parts.filterNot { isNonGenreOptionPart(it) }
        } else {
            parts.filter { canonicalOrNull(it) != null }
        }
    }

    /** True when an option speaks as at least one genre under the qualification. */
    fun isGenreSpeakingOption(option: String, primaryOrNamed: Boolean): Boolean {
        return speakingGenreParts(option, primaryOrNamed).isNotEmpty()
    }

    /** True when any of [optionNames] means [genre]. */
    fun offersGenre(optionNames: List<String>, genre: String): Boolean {
        return optionNames.any { matches(it, genre) }
    }

    /**
     * Index of the filter a genre search sets [genre] on:
     * the first genre-named filter offering it, else the
     * first filter offering it; -1 when no filter offers
     * it. The catalogue chip tap, Unified search and
     * Discover all set the genre through this one choice,
     * so the same genre lands on the same filter however
     * it was reached.
     */
    fun genreTargetIndex(filters: List<GenreFilterShape>, genre: String): Int {
        val named = filters.indexOfFirst { shape ->
            isGenreFilterName(shape.name) && offersGenre(shape.optionNames, genre)
        }
        if (named >= 0) return named
        return filters.indexOfFirst { offersGenre(it.optionNames, genre) }
    }

    /**
     * Index of the single option a genre search switches
     * on: an option whose part set is exactly [genre] wins
     * over a combined option that merely contains it, so
     * searching "Action" never switches on "Action,
     * Adventure" when a plain "Action" exists, and a Group
     * offering two combined matches switches on the first
     * one only. -1 when no option matches.
     */
    fun matchedOptionIndex(optionNames: List<String>, genre: String): Int {
        val exact = optionNames.indexOfFirst {
            genreOptionKey(it) == genreOptionKey(genre)
        }
        if (exact >= 0) return exact
        return optionNames.indexOfFirst { matches(it, genre) }
    }

    /**
     * True when a tag names only a format ("Manhwa", "Webtoon",
     * "Movie"): the cover badge already says the type, so such a
     * tag must not repeat it in the subtitle's genre slot.
     */
    fun isFormatTag(rawGenre: String): Boolean {
        val parts = rawGenre
            .split(Regex("[,/،&+|·]"))
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
        return parts.isNotEmpty() && parts.all { it in formatOptionNames }
    }

    /** The first genre tag that is a genre, not a format name; null when none is. */
    fun subtitleGenre(genres: List<String>?): String? {
        return genres?.firstOrNull { it.isNotBlank() && !isFormatTag(it) }
    }

    /**
     * Localized label for a source-side genre name in any language:
     * the name is canonicalized first, so "رومانسي" and "Romance"
     * both label through the same string. Null means the genre is
     * unknown and the raw source name should be shown.
     */
    fun labelResForRaw(rawGenre: String): StringResource? {
        // Combined labels ("Action, Adventure", "أكشن/مغامرة") split
        // first; the first part that names a known genre labels
        // the whole tag instead of falling through as unknown.
        return rawGenre
            .split(Regex("[,/،&+|·]"))
            .firstNotNullOfOrNull { part -> canonicalOrNull(part) }
            ?.let { labelRes(it) }
    }

    /** Localized chip label for a canonical genre, or null to show the raw name. */
    fun labelRes(canonicalGenre: String): StringResource? = when (canonicalGenre) {
        "Action" -> MR.strings.verse_genre_action
        "Adventure" -> MR.strings.verse_genre_adventure
        "Comedy" -> MR.strings.verse_genre_comedy
        "Drama" -> MR.strings.verse_genre_drama
        "Ecchi" -> MR.strings.verse_genre_ecchi
        "Fantasy" -> MR.strings.verse_genre_fantasy
        "Horror" -> MR.strings.verse_genre_horror
        "Mahou Shoujo" -> MR.strings.verse_genre_mahou_shoujo
        "Mecha" -> MR.strings.verse_genre_mecha
        "Music" -> MR.strings.verse_genre_music
        "Mystery" -> MR.strings.verse_genre_mystery
        "Psychological" -> MR.strings.verse_genre_psychological
        "Romance" -> MR.strings.verse_genre_romance
        "Sci-Fi" -> MR.strings.verse_genre_sci_fi
        "Slice of Life" -> MR.strings.verse_genre_slice_of_life
        "Sports" -> MR.strings.verse_genre_sports
        "Supernatural" -> MR.strings.verse_genre_supernatural
        "Thriller" -> MR.strings.verse_genre_thriller
        "Martial Arts" -> MR.strings.verse_genre_martial_arts
        "Isekai" -> MR.strings.verse_genre_isekai
        "Historical" -> MR.strings.verse_genre_historical
        "Harem" -> MR.strings.verse_genre_harem
        "School Life" -> MR.strings.verse_genre_school_life
        "Game" -> MR.strings.verse_genre_game
        "Military" -> MR.strings.verse_genre_military
        "Super Power" -> MR.strings.verse_genre_super_power
        "Shounen" -> MR.strings.verse_genre_shounen
        "Seinen" -> MR.strings.verse_genre_seinen
        "Shoujo" -> MR.strings.verse_genre_shoujo
        "Josei" -> MR.strings.verse_genre_josei
        "Parody" -> MR.strings.verse_genre_parody
        "Vampire" -> MR.strings.verse_genre_vampire
        "Demons" -> MR.strings.verse_genre_demons
        "Magic" -> MR.strings.verse_genre_magic
        "Police" -> MR.strings.verse_genre_police
        "Samurai" -> MR.strings.verse_genre_samurai
        "Space" -> MR.strings.verse_genre_space
        "Dementia" -> MR.strings.verse_genre_dementia
        "Yaoi" -> MR.strings.verse_genre_yaoi
        "Yuri" -> MR.strings.verse_genre_yuri
        "Shounen Ai" -> MR.strings.verse_genre_shounen_ai
        "Shoujo Ai" -> MR.strings.verse_genre_shoujo_ai
        else -> null
    }
}

/**
 * Work-type classification for source entries. The entry's own genre
 * and format tags decide first (a "Manhwa" tag means manhwa whatever
 * language the source speaks); the source language is only a fallback
 * proxy, and [ClassifiedType.contentDerived] says which one decided,
 * so the UI badges proxy types once per section instead of stamping
 * every cover with a guess.
 */
object VerseWorkClassifier {

    data class ClassifiedType(
        val type: WorkType,
        val contentDerived: Boolean,
    )

    fun classifyManga(genres: List<String>?, sourceLanguage: String): ClassifiedType {
        val tags = genres.orEmpty().map { VerseGenres.normalize(it) }
        val contentType = when {
            // Arabic manhua ("مانهوا صينية", normalized to
            // "مانهوا صينيه") contains the manhwa word, so it
            // must be decided before the manhwa branch.
            tags.any {
                it.contains("manhua") || it == "chinese" ||
                    it.contains("مانهوا صين") || it.contains("مانها صين") ||
                    it == "صيني" || it == "صينيه"
            } -> WorkType.MANHUA

            tags.any {
                it.contains("manhwa") || it.contains("webtoon") || it == "korean" ||
                    it.contains("long strip") || it.contains("long-strip") ||
                    it.contains("مانهوا") || it.contains("مانها") ||
                    it.contains("ويبتون") || it == "كوري" || it == "كوريه"
            } -> WorkType.MANHWA

            tags.any { it.contains("novel") || it.contains("روايه") } -> WorkType.NOVEL

            tags.any {
                it.contains("manga") || it == "japanese" ||
                    it.contains("مانغا") || it.contains("مانجا") ||
                    it == "ياباني" || it == "يابانيه"
            } -> WorkType.MANGA

            else -> null
        }
        return if (contentType != null) {
            ClassifiedType(contentType, contentDerived = true)
        } else {
            ClassifiedType(
                WorkType.fromSourceLanguage(sourceLanguage),
                contentDerived = false,
            )
        }
    }

    /**
     * The section's content-derived type: the most common
     * content-derived type among its entries, or null when every
     * entry fell back to the language proxy.
     */
    fun dominantContentType(types: List<ClassifiedType>): WorkType? {
        return types
            .filter { it.contentDerived }
            .groupingBy { it.type }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
    }
}
