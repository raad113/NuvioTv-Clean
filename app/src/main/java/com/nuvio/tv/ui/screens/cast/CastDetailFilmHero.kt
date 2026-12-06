package com.nuvio.tv.ui.screens.cast

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.core.tmdb.TmdbEnrichment
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.contentTextDirection

/**
 * NuvioTv-Clean: the top of a cast/crew page while the viewer is on one of the person's
 * films (the owner's pick, December 2026): the film's name (or title logo), year, age
 * rating, rating, genres, running time, the person's part and the story line. It has the
 * same size as the person's own top section, so the row below doesn't move. The film's
 * background picture is drawn behind the whole page by CastDetailContent.
 */
@Composable
internal fun CastFilmHero(film: MetaPreview, role: String?, extras: TmdbEnrichment?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = NuvioTheme.spacing.xxxl, end = NuvioTheme.spacing.xxxl,
                top = NuvioTheme.spacing.xxl, bottom = NuvioTheme.spacing.sm
            )
    ) {
        Column(modifier = Modifier.widthIn(max = 640.dp).height(240.dp)) {
            val logo = extras?.logo
            if (!logo.isNullOrBlank()) {
                AsyncImage(
                    model = logo,
                    contentDescription = film.name,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.heightIn(max = 72.dp).widthIn(max = 360.dp)
                )
            } else {
                Text(
                    text = extras?.localizedTitle ?: film.name,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Bold,
                        textDirection = film.name.contentTextDirection()
                    ),
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(10.dp))
            val facts = listOfNotNull(
                film.releaseInfo?.take(4)?.takeIf { it.isNotBlank() },
                extras?.ageRating?.takeIf { it.isNotBlank() },
                (extras?.rating?.toFloat() ?: film.imdbRating)?.takeIf { it > 0f }?.let { "★ " + String.format(java.util.Locale.US, "%.1f", it) },
                extras?.genres?.take(2)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
                extras?.runtimeMinutes?.takeIf { it > 0 }?.let { m ->
                    if (m >= 60) CleanText.t("${m / 60}h ${m % 60}m", "${m / 60}س ${m % 60}د") else CleanText.t("${m}m", "${m}د")
                },
            )
            if (facts.isNotEmpty()) {
                Text(
                    text = facts.joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyLarge,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            roleText(role)?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = NuvioTheme.colors.Secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val story = extras?.description ?: film.description
            if (!story.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = story,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = 20.sp,
                        textDirection = story.contentTextDirection()
                    ),
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(Modifier.weight(1f))
    }
}

/** "as Jack Dawson", "Director"... from PersonDetail.roles ("cast:..." / "crew:..."). */
private fun roleText(role: String?): String? {
    role ?: return null
    return when {
        role.startsWith("cast:") -> {
            val name = role.removePrefix("cast:")
            if (name.equals("Self", true) || name.equals("Himself", true) || name.equals("Herself", true)) null
            else CleanText.t("as $name", "بدور $name")
        }
        role.startsWith("crew:") -> when (val job = role.removePrefix("crew:")) {
            "Director" -> CleanText.t("Director", "مخرج")
            "Co-Director" -> CleanText.t("Co-director", "مخرج مشارك")
            "Writer", "Screenplay" -> CleanText.t("Writer", "كاتب")
            "Story" -> CleanText.t("Story", "القصة")
            else -> job
        }
        else -> null
    }
}
