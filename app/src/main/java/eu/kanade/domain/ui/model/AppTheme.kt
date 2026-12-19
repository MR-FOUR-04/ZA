package eu.kanade.domain.ui.model

import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.theme_cloudflare
import tachiyomi.i18n.aniyomi.theme_cottoncandy
import tachiyomi.i18n.aniyomi.theme_doom
import tachiyomi.i18n.aniyomi.theme_matrix
import tachiyomi.i18n.aniyomi.theme_mocha
import tachiyomi.i18n.aniyomi.theme_sapphire
import tachiyomi.i18n.label_default
import tachiyomi.i18n.theme_greenapple
import tachiyomi.i18n.theme_lavender
import tachiyomi.i18n.theme_midnightdusk
import tachiyomi.i18n.theme_monet
import tachiyomi.i18n.theme_monochrome
import tachiyomi.i18n.theme_nord
import tachiyomi.i18n.theme_strawberrydaiquiri
import tachiyomi.i18n.theme_tako
import tachiyomi.i18n.theme_tealturquoise
import tachiyomi.i18n.theme_tidalwave
import tachiyomi.i18n.theme_verse
import tachiyomi.i18n.theme_yinyang
import tachiyomi.i18n.theme_yotsuba

enum class AppTheme(val titleRes: StringResource?) {
    VERSE(MR.strings.theme_verse),
    DEFAULT(MR.strings.label_default),
    MONET(MR.strings.theme_monet),
    CLOUDFLARE(AYMR.strings.theme_cloudflare),
    COTTONCANDY(AYMR.strings.theme_cottoncandy),
    DOOM(AYMR.strings.theme_doom),
    GREEN_APPLE(MR.strings.theme_greenapple),
    LAVENDER(MR.strings.theme_lavender),
    MATRIX(AYMR.strings.theme_matrix),
    MIDNIGHT_DUSK(MR.strings.theme_midnightdusk),
    MOCHA(AYMR.strings.theme_mocha),
    SAPPHIRE(AYMR.strings.theme_sapphire),
    NORD(MR.strings.theme_nord),
    STRAWBERRY_DAIQUIRI(MR.strings.theme_strawberrydaiquiri),
    TAKO(MR.strings.theme_tako),
    TEALTURQUOISE(MR.strings.theme_tealturquoise),
    TIDAL_WAVE(MR.strings.theme_tidalwave),
    YINYANG(MR.strings.theme_yinyang),
    YOTSUBA(MR.strings.theme_yotsuba),
    MONOCHROME(MR.strings.theme_monochrome),

    // Deprecated
    DARK_BLUE(null),
    HOT_PINK(null),
    BLUE(null),
}
