package com.henriquesebastiao.downtify.feature.podcasts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.henriquesebastiao.downtify.R
import com.henriquesebastiao.downtify.core.designsystem.component.Artwork
import com.henriquesebastiao.downtify.core.designsystem.component.DowntifyIcons
import com.henriquesebastiao.downtify.core.designsystem.component.PhonePreviews
import com.henriquesebastiao.downtify.core.designsystem.component.PillTabs
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyShape
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.designsystem.theme.Spacing
import com.henriquesebastiao.downtify.core.model.ResolvedShow
import com.henriquesebastiao.downtify.core.model.SearchResultShow

/**
 * The add-podcast sheet: search iTunes or paste a feed link, then subscribe. Subscribing
 * needs a web session, so the sheet shows a sign-in step when it has none.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPodcastSheet(
    state: AddPodcastSheetState,
    subscribedFeeds: Set<String>,
    initialUsername: String,
    onDismiss: () -> Unit,
    onTabSelect: (AddPodcastTab) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onLinkTextChange: (String) -> Unit,
    onResolve: () -> Unit,
    onSubscribe: (ResolvedShow) -> Unit,
    onSignIn: (String, String) -> Unit,
    onDismissSignIn: () -> Unit,
    onClearSignInError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.visible) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, modifier = modifier) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(
                stringResource(
                    if (state.signInVisible) R.string.podcasts_sign_in_title else R.string.podcasts_add_sheet_title,
                ),
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
            if (state.signInVisible) {
                PodcastSignInForm(
                    initialUsername = initialUsername,
                    signingIn = state.signingIn,
                    error = state.signInError,
                    onSignIn = onSignIn,
                    onErrorConsumed = onClearSignInError,
                )
                TextButton(onClick = onDismissSignIn, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.podcasts_action_cancel))
                }
            } else {
                PillTabs(
                    tabs = listOf(
                        stringResource(R.string.podcasts_search_tab),
                        stringResource(R.string.podcasts_link_tab),
                    ),
                    selectedIndex = state.tab.ordinal,
                    onSelect = { onTabSelect(AddPodcastTab.entries[it]) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                )
                when (state.tab) {
                    AddPodcastTab.Search -> SearchTab(
                        state = state,
                        subscribedFeeds = subscribedFeeds,
                        onSearchQueryChange = onSearchQueryChange,
                        onSearch = onSearch,
                        onSubscribe = onSubscribe,
                    )

                    AddPodcastTab.Link -> LinkTab(
                        state = state,
                        subscribedFeeds = subscribedFeeds,
                        onLinkTextChange = onLinkTextChange,
                        onResolve = onResolve,
                        onSubscribe = onSubscribe,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchTab(
    state: AddPodcastSheetState,
    subscribedFeeds: Set<String>,
    onSearchQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSubscribe: (ResolvedShow) -> Unit,
) {
    OutlinedTextField(
        value = state.searchQuery,
        onValueChange = onSearchQueryChange,
        label = { Text(stringResource(R.string.podcasts_search_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        trailingIcon = {
            TextButton(onClick = onSearch, enabled = state.searchQuery.isNotBlank() && !state.searching) {
                Text(stringResource(R.string.podcasts_search_tab))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    when {
        state.searching -> Box(Modifier.fillMaxWidth().padding(Spacing.lg), contentAlignment = Alignment.Center) {
            CircularWavyProgressIndicator()
        }

        state.searchResults.isEmpty() && state.searchQuery.isNotBlank() ->
            Text(
                stringResource(R.string.podcasts_search_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = Spacing.sm),
            )

        else -> LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            items(state.searchResults, key = { it.feedUrl.ifBlank { it.name } }) { result ->
                SearchResultRow(
                    result = result,
                    subscribed = result.feedUrl in subscribedFeeds,
                    subscribing = state.subscribing,
                    onSubscribe = {
                        onSubscribe(
                            ResolvedShow(
                                name = result.name,
                                author = result.author,
                                description = "",
                                artworkUrl = result.artworkUrl,
                                feedUrl = result.feedUrl,
                                sourceUrl = result.feedUrl,
                                episodes = emptyList(),
                                matchedEpisodeGuid = null,
                                alreadySubscribed = false,
                            ),
                        )
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchResultRow(
    result: SearchResultShow,
    subscribed: Boolean,
    subscribing: Boolean,
    onSubscribe: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            url = result.artworkUrl.ifBlank { null },
            contentDescription = null,
            shape = DowntifyShape.ArtworkThumb,
            placeholderIcon = DowntifyIcons.Podcasts,
            modifier = Modifier.size(56.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                result.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (result.author.isNotBlank()) {
                Text(
                    result.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (subscribed) {
            Text(
                stringResource(R.string.podcasts_subscribed),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            FilledTonalButton(
                onClick = onSubscribe,
                enabled = !subscribing && result.feedUrl.isNotBlank(),
            ) {
                Text(stringResource(R.string.podcasts_subscribe))
            }
        }
    }
}

@Composable
private fun LinkTab(
    state: AddPodcastSheetState,
    subscribedFeeds: Set<String>,
    onLinkTextChange: (String) -> Unit,
    onResolve: () -> Unit,
    onSubscribe: (ResolvedShow) -> Unit,
) {
    OutlinedTextField(
        value = state.linkText,
        onValueChange = onLinkTextChange,
        label = { Text(stringResource(R.string.podcasts_link_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onResolve() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = onResolve,
        enabled = state.linkText.isNotBlank() && !state.resolving,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.resolving) {
            CircularWavyProgressIndicator(Modifier.size(20.dp))
            Text(stringResource(R.string.podcasts_resolving), modifier = Modifier.padding(start = Spacing.sm))
        } else {
            Text(stringResource(R.string.podcasts_subscribe))
        }
    }
    state.resolvedShow?.let { show ->
        ResolvedShowCard(
            show = show,
            subscribed = show.feedUrl in subscribedFeeds,
            subscribing = state.subscribing,
            onSubscribe = { onSubscribe(show) },
        )
    }
}

@Composable
private fun ResolvedShowCard(show: ResolvedShow, subscribed: Boolean, subscribing: Boolean, onSubscribe: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            url = show.artworkUrl.ifBlank { null },
            contentDescription = null,
            shape = DowntifyShape.ArtworkThumb,
            placeholderIcon = DowntifyIcons.Podcasts,
            modifier = Modifier.size(64.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(
                show.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (show.author.isNotBlank()) {
                Text(
                    show.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (subscribed) {
            Text(
                stringResource(R.string.podcasts_subscribed),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            FilledTonalButton(onClick = onSubscribe, enabled = !subscribing) {
                Text(stringResource(R.string.podcasts_subscribe))
            }
        }
    }
}

/**
 * The inline sign-in step. Keeps the typed username and password in synchronous state and
 * explains why the account password is needed once.
 */
@Composable
fun PodcastSignInForm(
    initialUsername: String,
    signingIn: Boolean,
    error: SignInError?,
    onSignIn: (String, String) -> Unit,
    onErrorConsumed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var username by remember { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(stringResource(R.string.podcasts_sign_in_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.podcasts_sign_in_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = username,
            onValueChange = {
                username = it
                if (error != null) onErrorConsumed()
            },
            label = { Text(stringResource(R.string.podcasts_sign_in_username_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                if (error != null) onErrorConsumed()
            },
            label = { Text(stringResource(R.string.podcasts_sign_in_password_hint)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (!signingIn) onSignIn(username, password) }),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { SignInErrorText(it) }
        Button(
            onClick = { onSignIn(username, password) },
            enabled = !signingIn && username.isNotBlank() && password.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (signingIn) {
                CircularWavyProgressIndicator(Modifier.size(20.dp))
            } else {
                Text(stringResource(R.string.podcasts_sign_in_button))
            }
        }
    }
}

@Composable
private fun SignInErrorText(error: SignInError) {
    val message = when (error) {
        SignInError.WrongPassword -> stringResource(R.string.podcasts_sign_in_wrong_password)

        is SignInError.RateLimited ->
            stringResource(R.string.podcasts_sign_in_rate_limited, error.retryAfterSeconds)

        SignInError.Disabled -> stringResource(R.string.podcasts_sign_in_disabled)

        SignInError.Failed -> stringResource(R.string.load_error_failed)
    }
    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@PhonePreviews
@Composable
private fun AddPodcastSheetPreview() {
    DowntifyTheme {
        AddPodcastSheet(
            state = AddPodcastSheetState(visible = true, tab = AddPodcastTab.Search, searchQuery = "Radiolab"),
            subscribedFeeds = emptySet(),
            initialUsername = "maria",
            onDismiss = {},
            onTabSelect = {},
            onSearchQueryChange = {},
            onSearch = {},
            onLinkTextChange = {},
            onResolve = {},
            onSubscribe = {},
            onSignIn = { _, _ -> },
            onDismissSignIn = {},
            onClearSignInError = {},
        )
    }
}

@PhonePreviews
@Composable
private fun PodcastSignInFormPreview() {
    DowntifyTheme {
        PodcastSignInForm(
            initialUsername = "maria",
            signingIn = false,
            error = SignInError.WrongPassword,
            onSignIn = { _, _ -> },
            onErrorConsumed = {},
            modifier = Modifier.padding(Spacing.lg),
        )
    }
}
