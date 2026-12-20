package io.ymusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.ymusic.dynamicengine.yt.YtFeedItem
import io.ymusic.player.QueueOrigin
import io.ymusic.settings.AppSettings
import io.ymusic.settings.flow
import io.ymusic.settings.put
import io.ymusic.sonora.music.SonoraGenre
import io.ymusic.sonora.music.SonoraGenres
import io.ymusic.sonora.music.SonoraRecommender
import io.ymusic.ui.playhistory.PlayAgainSession
import io.ymusic.ui.resources.Res
import io.ymusic.ui.resources.error_generic
import io.ymusic.ui.resources.n_songs
import io.ymusic.ui.resources.play_again_resume
import io.ymusic.ui.resources.play_again_track_of
import io.ymusic.ui.resources.play_all
import io.ymusic.ui.resources.section_downloads
import io.ymusic.ui.resources.section_play_again
import io.ymusic.ui.resources.section_settings
import io.ymusic.ui.resources.shuffle_all
import io.ymusic.ui.resources.sonora_done
import io.ymusic.ui.resources.sonora_genre_all
import io.ymusic.ui.resources.sonora_genre_mix
import io.ymusic.ui.resources.sonora_genres_subtitle
import io.ymusic.ui.resources.sonora_genres_title
import io.ymusic.ui.resources.sonora_greeting_afternoon
import io.ymusic.ui.resources.sonora_greeting_evening
import io.ymusic.ui.resources.sonora_greeting_morning
import io.ymusic.ui.resources.sonora_liked_songs
import io.ymusic.ui.resources.sonora_local_music
import io.ymusic.ui.resources.sonora_made_for_you
import io.ymusic.ui.resources.sonora_personalize_hint
import io.ymusic.ui.resources.sonora_pick_genres
import io.ymusic.ui.resources.sonora_theme_picker_title
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

private data class QuickTileData(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val icon: ImageVector = Icons.Outlined.MusicNote,
    val accentTile: Boolean = false,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalTime::class)
@Composable
internal fun SonoraHomeHeader(graph: AppGraph, coordinator: PlaybackCoordinator) {
    val store = graph.playHistory?.playAgain
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val navigate = LocalNavigateToSection.current
    val genericError = stringResource(Res.string.error_generic)
    val log = remember(graph) { graph.logger?.fork("sonora-home") }

    var sessions by remember(store) { mutableStateOf<List<PlayAgainSession>>(emptyList()) }
    var topYoutube by remember(graph.playHistory) { mutableStateOf<List<YtFeedItem>>(emptyList()) }
    var localSongCount by remember(graph.mediaStore) { mutableStateOf<Int?>(null) }
    var localArtists by remember(graph.mediaStore) { mutableStateOf<List<String>>(emptyList()) }
    val likedTracks by graph.likedTracks.tracks.collectAsStateWithLifecycle()
    val selectedGenres by graph.tasteStore.selectedGenres.collectAsStateWithLifecycle()
    val currentTheme by remember(graph) { graph.settings.flow(AppSettings.theme) }.collectAsStateWithLifecycle()

    var activeGenreId by remember { mutableStateOf<String?>(null) }
    var genrePickerOpen by remember { mutableStateOf(false) }
    var themePickerOpen by remember { mutableStateOf(false) }
    var mixItems by remember { mutableStateOf<List<YtFeedItem>>(emptyList()) }
    var loadingMix by remember { mutableStateOf(false) }

    LaunchedEffect(store, genericError) {
        if (store == null) return@LaunchedEffect
        store.changes.onStart { emit(Unit) }.collectLatest {
            try {
                sessions = store.sessions()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log?.log(kmpcommon.log.Logger.Level.WARN, "recent listening failed to load", error)
                sessions = emptyList()
                snackbar(genericError)
            }
        }
    }

    LaunchedEffect(graph.playHistory) {
        val history = graph.playHistory ?: return@LaunchedEffect
        history.changes.onStart { emit(Unit) }.collectLatest {
            try {
                topYoutube = history.youtubeTopChart(limit = 30)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log?.log(kmpcommon.log.Logger.Level.WARN, "top youtube history failed", error)
            }
        }
    }

    LaunchedEffect(graph.mediaStore) {
        val mediaStore = graph.mediaStore ?: return@LaunchedEffect
        mediaStore.itemsChanges().onStart { emit(Unit) }.collectLatest {
            try {
                val all = mediaStore.allItems()
                localSongCount = all.size
                localArtists = all.mapNotNull { it.artist?.takeIf(String::isNotBlank) }.distinct().take(40)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log?.log(kmpcommon.log.Logger.Level.WARN, "local song count failed", error)
            }
        }
    }

    val profile = remember(selectedGenres, likedTracks, topYoutube, localArtists) {
        graph.tasteStore.buildProfile(
            likedTracks = likedTracks,
            topYoutubeTracks = topYoutube,
            localArtists = localArtists,
        )
    }

    // Fetch real personalized tracks ("Made for you" or active "<Genre> Mix") whenever taste or active genre changes.
    LaunchedEffect(profile, activeGenreId) {
        if (activeGenreId == null && !profile.hasSignals) {
            mixItems = emptyList()
            loadingMix = false
            return@LaunchedEffect
        }
        loadingMix = true
        try {
            mixItems = SonoraRecommender.fetchPersonalizedMix(
                engines = graph.engines,
                profile = profile,
                activeGenreId = activeGenreId,
                limit = 16,
                logger = log,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            log?.log(kmpcommon.log.Logger.Level.WARN, "personalized mix fetch failed", error)
        } finally {
            loadingMix = false
        }
    }

    val hour = remember {
        Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())
            .toLocalDateTime(TimeZone.currentSystemDefault()).hour
    }
    val greeting = stringResource(
        when (hour) {
            in 5..11 -> Res.string.sonora_greeting_morning
            in 12..17 -> Res.string.sonora_greeting_afternoon
            else -> Res.string.sonora_greeting_evening
        },
    )

    val likedTitle = stringResource(Res.string.sonora_liked_songs)
    val likedSub = pluralStringResource(Res.plurals.n_songs, likedTracks.size, likedTracks.size)
    val localTitle = stringResource(Res.string.sonora_local_music)
    val localSub = localSongCount?.let { pluralStringResource(Res.plurals.n_songs, it, it) }

    val quickTiles = buildList {
        add(
            QuickTileData(
                id = "quick:liked",
                title = likedTitle,
                subtitle = likedSub,
                icon = Icons.Default.Favorite,
                accentTile = true,
                onClick = {
                    if (likedTracks.isNotEmpty()) {
                        coordinator.player.setQueue(
                            likedTracks.map { it.toPlayableItem() },
                            playIndex = 0,
                            origin = QueueOrigin.Playlist,
                        )
                    } else {
                        navigate(AppSection.Library)
                    }
                },
            ),
        )
        if (graph.mediaStore != null) {
            add(
                QuickTileData(
                    id = "quick:local",
                    title = localTitle,
                    subtitle = localSub,
                    icon = Icons.Outlined.LibraryMusic,
                    onClick = { navigate(AppSection.Library) },
                ),
            )
        }
        sessions.take(4).forEach { session ->
            add(
                QuickTileData(
                    id = "quick:${session.queueId}",
                    title = session.title,
                    artworkUrl = session.thumbnailUrl,
                    onClick = {
                        scope.launch {
                            try {
                                if (!coordinator.playAgain(session)) snackbar(genericError)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                log?.log(kmpcommon.log.Logger.Level.WARN, "quick resume failed", error)
                                snackbar(genericError)
                            }
                        }
                    },
                ),
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Greeting + quick Theme Switcher + Downloads + Settings
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                greeting,
                style = MaterialTheme.typography.headlineMedium,
                color = DesignColors.InkStrong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ActionIcon(
                Icons.Outlined.Palette,
                stringResource(Res.string.sonora_theme_picker_title),
                tint = DesignColors.Accent,
                onClick = { themePickerOpen = true },
            )
            if (graph.downloads != null) {
                ActionIcon(
                    Icons.Outlined.FileDownload,
                    stringResource(Res.string.section_downloads),
                    tint = DesignColors.InkMuted,
                    onClick = { navigate(AppSection.Downloads) },
                )
            }
            ActionIcon(
                Icons.Outlined.Settings,
                stringResource(Res.string.section_settings),
                tint = DesignColors.InkMuted,
                onClick = { navigate(AppSection.Settings) },
            )
        }

        // Easy one-tap Genre & Vibe Bar
        SonoraGenreChipBar(
            selectedGenres = selectedGenres,
            activeGenreId = activeGenreId,
            onSelectActive = { genreId ->
                activeGenreId = if (activeGenreId == genreId) null else genreId
                if (genreId != null && selectedGenres.isEmpty()) {
                    scope.launch { graph.tasteStore.toggleGenre(genreId) }
                }
            },
            onOpenPicker = { genrePickerOpen = true },
        )

        // Onboarding prompt for new users with no genres picked yet
        if (selectedGenres.isEmpty()) {
            SonoraPersonalizeBanner(onPickGenres = { genrePickerOpen = true })
        }

        // Compact Quick Access 2-column grid
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            quickTiles.chunked(2).forEach { rowTiles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowTiles.forEach { tile ->
                        QuickAccessTile(tile, Modifier.weight(1f))
                    }
                    if (rowTiles.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        // Live personalized "Made for you" or "<Genre> Mix" carousel
        val activeGenreLabel = activeGenreId?.let { SonoraGenres.find(it)?.label }
        val mixTitle = if (activeGenreLabel != null) {
            stringResource(Res.string.sonora_genre_mix, activeGenreLabel)
        } else {
            stringResource(Res.string.sonora_made_for_you)
        }
        if (loadingMix || mixItems.isNotEmpty()) {
            SonoraPersonalizedMixCarousel(
                title = mixTitle,
                items = mixItems,
                loading = loadingMix,
                onPlayIndex = { idx ->
                    coordinator.playAll(mixItems, startIndex = idx, shuffle = false)
                },
                onShuffle = {
                    if (mixItems.isNotEmpty()) {
                        coordinator.playAll(mixItems, startIndex = mixItems.indices.random(), shuffle = true)
                    }
                },
            )
        }

        val recent = sessions.take(10)
        if (recent.isNotEmpty() && activeGenreId == null) {
            SonoraRecentCarousel(recent) { session ->
                scope.launch {
                    try {
                        if (!coordinator.playAgain(session)) snackbar(genericError)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        log?.log(kmpcommon.log.Logger.Level.WARN, "recent listening failed to resume", error)
                        snackbar(genericError)
                    }
                }
            }
        }
    }

    if (genrePickerOpen) {
        SonoraGenrePickerDialog(
            selectedGenres = selectedGenres,
            onToggle = { id -> scope.launch { graph.tasteStore.toggleGenre(id) } },
            onDismiss = { genrePickerOpen = false },
        )
    }
    if (themePickerOpen) {
        SonoraThemePickerDialog(
            currentTheme = currentTheme,
            onSelect = { value ->
                scope.launch {
                    graph.settings.put(AppSettings.theme, value)
                    graph.settings.put(AppSettings.themeAccent, "")
                }
            },
            onDismiss = { themePickerOpen = false },
        )
    }
}

@Composable
internal fun SonoraHomeRecent(graph: AppGraph, coordinator: PlaybackCoordinator) {
    SonoraHomeHeader(graph, coordinator)
}

@Composable
private fun SonoraGenreChipBar(
    selectedGenres: Set<String>,
    activeGenreId: String?,
    onSelectActive: (String?) -> Unit,
    onOpenPicker: () -> Unit,
) {
    val displayedGenres: List<SonoraGenre> = remember(selectedGenres) {
        if (selectedGenres.isNotEmpty()) {
            selectedGenres.mapNotNull(SonoraGenres::find)
        } else {
            SonoraGenres.all.take(6)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val allSelected = activeGenreId == null
        GenreFilterPill(
            label = stringResource(Res.string.sonora_genre_all),
            selected = allSelected,
            onClick = { onSelectActive(null) },
        )
        displayedGenres.forEach { genre ->
            GenreFilterPill(
                label = genre.label,
                selected = activeGenreId == genre.id,
                onClick = { onSelectActive(genre.id) },
            )
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(DesignColors.SurfaceElevated)
                .border(1.dp, DesignColors.Accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                .clickable(role = Role.Button, onClick = onOpenPicker)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp), tint = DesignColors.Accent)
            Text(
                stringResource(Res.string.sonora_pick_genres),
                style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = DesignColors.Accent),
            )
        }
    }
}

@Composable
private fun GenreFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(999.dp)
    Text(
        label,
        style = TextStyle(
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) DesignColors.OnAccent else DesignColors.Ink,
        ),
        modifier = Modifier
            .clip(shape)
            .background(if (selected) DesignColors.Accent else DesignColors.FieldPill)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun SonoraPersonalizeBanner(onPickGenres: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        DesignColors.Accent.copy(alpha = 0.18f),
                        DesignColors.SurfaceElevated,
                    ),
                ),
            )
            .border(1.dp, DesignColors.Accent.copy(alpha = 0.35f), shape)
            .clickable(role = Role.Button, onClick = onPickGenres)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(DesignColors.Accent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = DesignColors.OnAccent, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(Res.string.sonora_genres_title),
                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DesignColors.InkStrong),
            )
            Text(
                stringResource(Res.string.sonora_personalize_hint),
                style = TextStyle(fontSize = 12.sp, color = DesignColors.InkSecondary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SonoraGenrePickerDialog(
    selectedGenres: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ElevatedBarDialog(
        title = stringResource(Res.string.sonora_genres_title),
        onDismiss = onDismiss,
        canScrollBackward = false,
        canScrollForward = false,
        buttons = {
            DialogSecondaryButton(stringResource(Res.string.sonora_done), onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                stringResource(Res.string.sonora_genres_subtitle),
                style = TextStyle(fontSize = 13.sp, color = DesignColors.InkSecondary),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SonoraGenres.all.forEach { genre ->
                    val picked = genre.id in selectedGenres
                    val shape = RoundedCornerShape(999.dp)
                    Row(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (picked) DesignColors.Accent else DesignColors.FieldPill)
                            .border(
                                1.dp,
                                if (picked) DesignColors.Accent else DesignColors.OutlineSoft.copy(alpha = 0.35f),
                                shape,
                            )
                            .clickable(role = Role.Checkbox) { onToggle(genre.id) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (picked) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = DesignColors.OnAccent)
                        }
                        Text(
                            genre.label,
                            style = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                                color = if (picked) DesignColors.OnAccent else DesignColors.InkStrong,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SonoraPersonalizedMixCarousel(
    title: String,
    items: List<YtFeedItem>,
    loading: Boolean,
    onPlayIndex: (Int) -> Unit,
    onShuffle: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = DesignColors.InkStrong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (items.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(DesignColors.Accent)
                        .clickable(role = Role.Button) { onPlayIndex(0) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp), tint = DesignColors.OnAccent)
                    Text(
                        stringResource(Res.string.play_all),
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DesignColors.OnAccent),
                    )
                }
                ActionIcon(
                    Icons.Default.Shuffle,
                    stringResource(Res.string.shuffle_all),
                    tint = DesignColors.InkMuted,
                    iconSize = 20.dp,
                    hitSize = 34.dp,
                    onClick = onShuffle,
                )
            }
        }
        if (loading && items.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp), color = DesignColors.Accent, strokeWidth = 2.5.dp)
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(items, key = { _, item -> item.id }) { idx, item ->
                    PersonalizedTrackCard(item) { onPlayIndex(idx) }
                }
            }
        }
    }
}

@Composable
private fun PersonalizedTrackCard(item: YtFeedItem, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val thumbUrl = item.thumbs.lastOrNull()?.url ?: youtubeThumbUrl(item.id)
    Column(
        Modifier
            .width(148.dp)
            .clip(shape)
            .background(DesignColors.SurfaceElevated)
            .border(1.dp, DesignColors.OutlineSoft.copy(alpha = 0.25f), shape)
            .clickable(onClick = onClick, role = Role.Button)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            ArtImage(thumbUrl, RoundedCornerShape(12.dp)) {
                ThumbPlaceholder(Icons.Outlined.MusicNote, 28.dp)
            }
            Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .size(34.dp).clip(CircleShape).background(DesignColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = DesignColors.OnAccent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            item.title,
            color = DesignColors.InkStrong,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            item.channelTitle ?: item.subtitleLine1.orEmpty(),
            color = DesignColors.InkSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuickAccessTile(tile: QuickTileData, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(shape)
            .background(DesignColors.SurfaceElevated)
            .border(1.dp, DesignColors.OutlineSoft.copy(alpha = 0.25f), shape)
            .clickable(onClick = tile.onClick, role = Role.Button),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .then(
                    if (tile.accentTile) {
                        Modifier.background(
                            Brush.linearGradient(
                                listOf(
                                    DesignColors.Accent,
                                    DesignColors.Accent.copy(alpha = 0.65f),
                                ),
                            ),
                        )
                    } else {
                        Modifier.background(DesignColors.PlaceholderDim)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (tile.artworkUrl != null) {
                ArtImage(tile.artworkUrl, RoundedCornerShape(0.dp)) {
                    Icon(tile.icon, contentDescription = null, tint = DesignColors.PlaceholderIcon, modifier = Modifier.size(22.dp))
                }
            } else {
                Icon(
                    tile.icon,
                    contentDescription = null,
                    tint = if (tile.accentTile) DesignColors.OnAccent else DesignColors.Accent,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                tile.title,
                color = DesignColors.InkStrong,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (tile.subtitle == null) 2 else 1,
                lineHeight = 16.sp,
                overflow = TextOverflow.Ellipsis,
            )
            tile.subtitle?.let { sub ->
                Text(
                    sub,
                    color = DesignColors.InkSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SonoraRecentCarousel(
    recent: List<PlayAgainSession>,
    onResume: (PlayAgainSession) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(Res.string.section_play_again),
            style = MaterialTheme.typography.titleLarge,
            color = DesignColors.InkStrong,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(recent, key = { it.queueId }) { session ->
                RecentListeningCard(session) { onResume(session) }
            }
        }
    }
}

@Composable
private fun RecentListeningCard(session: PlayAgainSession, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .width(150.dp)
            .clip(shape)
            .background(DesignColors.SurfaceElevated)
            .border(1.dp, DesignColors.OutlineSoft.copy(alpha = 0.25f), shape)
            .clickable(onClick = onClick, role = Role.Button)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            ArtImage(session.thumbnailUrl, RoundedCornerShape(12.dp)) {
                ThumbPlaceholder(Icons.Outlined.MusicNote, 28.dp)
            }
            Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .size(36.dp).clip(CircleShape).background(DesignColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    stringResource(Res.string.play_again_resume),
                    tint = DesignColors.OnAccent,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Text(
            session.title,
            color = DesignColors.InkStrong,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(Res.string.play_again_track_of, session.queueIndex + 1, session.queueSize),
            color = DesignColors.InkSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LinearProgressIndicator(
            progress = {
                if (session.durationMs > 0) {
                    (session.positionMs.toFloat() / session.durationMs).coerceIn(0f, 1f)
                } else {
                    0f
                }
            },
            modifier = Modifier.fillMaxWidth().height(2.5.dp).clip(RoundedCornerShape(2.dp)),
            color = DesignColors.Accent,
            trackColor = DesignColors.Divider,
            drawStopIndicator = {},
            gapSize = 0.dp,
        )
    }
}
