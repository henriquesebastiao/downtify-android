package com.henriquesebastiao.downtify.feature.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.BuyLink
import com.henriquesebastiao.downtify.core.model.BuyLinks
import com.henriquesebastiao.downtify.core.model.BuyTarget
import com.henriquesebastiao.downtify.ui.common.GroupedList
import com.henriquesebastiao.downtify.ui.common.GroupedRow
import com.henriquesebastiao.downtify.ui.common.RowAction
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * "Support the artist" for a song's menu (or an album's, an artist's): opens the sheet of where to
 * buy it. Null outside [SupportArtistHost].
 */
val LocalSupportArtist = compositionLocalOf<((BuyTarget) -> Unit)?> { null }

/** Provides [LocalSupportArtist] to [content] and shows the sheet over it while one is open. */
@Composable
fun SupportArtistHost(content: @Composable () -> Unit) {
    val model: SupportArtistViewModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalSupportArtist provides model::open, content = content)
    (state as? SupportArtistState.Open)?.let { open ->
        val uris = LocalUriHandler.current
        SupportArtistSheet(
            state = open,
            onOpen = { link -> runCatching { uris.openUri(link.url) } },
            onRetry = model::retry,
            onDismiss = model::close,
        )
    }
}

/**
 * Where to buy [state]'s target, as the web app's dialog lists it: the iTunes Store item with its
 * price (or a search), Bandcamp and Qobuz searches, the artist's own website. Each row opens the
 * link in the browser; nothing is bought here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportArtistSheet(
    state: SupportArtistState.Open,
    onOpen: (BuyLink) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        SupportArtistContent(state, onOpen, onRetry)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SupportArtistContent(state: SupportArtistState.Open, onOpen: (BuyLink) -> Unit, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(
                stringResource(R.string.support_artist),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.support_artist_body),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Text(
                state.target.heading,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val links = state.links
        when {
            state.failed -> Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.screen),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.support_artist_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.error,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
            }

            links == null -> LinearWavyProgressIndicator(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.lg),
            )

            else -> GroupedList(links.links.filter { it.opens }.map { link -> row(link, links, onOpen) })
        }
        Text(
            stringResource(R.string.support_artist_note),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.screen),
        )
        Spacer(Modifier.height(Spacing.sm))
    }
}

@Composable
private fun row(link: BuyLink, links: BuyLinks, onOpen: (BuyLink) -> Unit): GroupedRow {
    val locale = LocalConfiguration.current.locales[0]
    val price = link.price?.let { formatPrice(it, link.currency, locale) }
    val detail = when {
        link.isWebsite -> link.host
        link.match -> stringResource(R.string.support_artist_in_store)
        else -> stringResource(R.string.support_artist_search, links.query)
    }
    return GroupedRow(
        title = if (link.isWebsite) stringResource(R.string.support_artist_website) else link.label,
        summary = listOfNotNull(detail, price).joinToString(" · "),
        summaryValues = listOfNotNull(price),
        icon = storeIcon(link.store),
        action = RowAction.Click({ onOpen(link) }, DowntifyIcons.OpenInNew),
    )
}

private fun storeIcon(store: String): Int = when (store) {
    "itunes" -> DowntifyIcons.Song
    "bandcamp" -> DowntifyIcons.Album
    "qobuz" -> DowntifyIcons.Graphic
    BuyLink.WEBSITE -> DowntifyIcons.Artist
    else -> DowntifyIcons.OpenInNew
}

/** [price] in [currency] as [locale] writes money; the bare amount and code when the code is unknown. */
internal fun formatPrice(price: Double, currency: String, locale: Locale): String? {
    if (price <= 0 || currency.isBlank()) return null
    return try {
        NumberFormat.getCurrencyInstance(locale).apply { this.currency = Currency.getInstance(currency) }.format(price)
    } catch (_: IllegalArgumentException) {
        "$price $currency"
    }
}

private val previewLinks = BuyLinks(
    query = "Portishead Roads",
    links = listOf(
        BuyLink("itunes", "iTunes Store", "https://music.apple.com/us/album/roads/1", true, 1.29, "USD"),
        BuyLink("bandcamp", "Bandcamp", "https://bandcamp.com/search?q=Portishead+Roads", false, null, ""),
        BuyLink("qobuz", "Qobuz", "https://www.qobuz.com/us-en/search/tracks/Portishead", false, null, ""),
        BuyLink(BuyLink.WEBSITE, "Official website", "https://www.portishead.co.uk", true, null, ""),
    ),
)

@PhonePreviews
@Composable
private fun SupportArtistPreview() {
    DowntifyTheme {
        Surface {
            SupportArtistContent(
                SupportArtistState.Open(BuyTarget("Portishead", title = "Roads"), previewLinks),
                onOpen = {},
                onRetry = {},
            )
        }
    }
}

@PhonePreviews
@Composable
private fun SupportArtistFailedPreview() {
    DowntifyTheme {
        Surface {
            SupportArtistContent(
                SupportArtistState.Open(BuyTarget("Portishead"), failed = true),
                onOpen = {},
                onRetry = {},
            )
        }
    }
}
