@file:OptIn(ExperimentalFoundationApi::class)

package com.agmada.tide.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agmada.tide.data.Album
import com.agmada.tide.data.Artist
import com.agmada.tide.data.Library
import com.agmada.tide.data.PlaylistView
import com.agmada.tide.data.Tags
import kotlinx.coroutines.delay

/** The library's pages, one per item in the floating bar. */
enum class Tab(val glyph: Glyphs) { Songs(Glyphs.Note), Albums(Glyphs.Album), Artists(Glyphs.Artist), Playlists(Glyphs.Playlist), Folders(Glyphs.Folder) }

/** Room a list leaves at its end so its last row clears the mini player and the floating bar. */
val LocalBottomInset = staticCompositionLocalOf { 110.dp }

enum class Sort(val label: String) { Title("A–Z"), Artist("Artist"), Added("Recently added"), Year("Year"), Count("Most songs") }

private val sortsFor = mapOf(
    Tab.Songs to listOf(Sort.Title, Sort.Artist, Sort.Added),
    Tab.Albums to listOf(Sort.Title, Sort.Artist, Sort.Year, Sort.Added),
    Tab.Artists to listOf(Sort.Title, Sort.Count),
)

/** The page picked in the floating bar. Each page keeps its own scroll position. */
@Composable
fun LibraryScreen(model: AppModel, library: Library?, playlists: List<PlaylistView>, now: NowState) {
    val pages = rememberSaveableStateHolder()
    AnimatedContent(model.libraryTab, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) }, label = "page") { tab ->
        pages.SaveableStateProvider(tab.name) { LibraryPage(model, tab, library, playlists, now) }
    }
}

@Composable
private fun LibraryPage(model: AppModel, tab: Tab, library: Library?, playlists: List<PlaylistView>, now: NowState) {
    // Sorts live in the model so they're still there after visiting an album.
    var sorts by model::librarySorts
    val listState = rememberLazyListState()
    // Tapping the page you're already on scrolls it back to the top.
    LaunchedEffect(tab) { model.scrollToTop.collect { if (it == tab) listState.animateScrollToItem(0) } }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = LocalBottomInset.current)) {
        item(key = "header") {
            Row(Modifier.statusBarsPadding().padding(start = 20.dp, end = 10.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tab.name, style = Type.display, modifier = Modifier.weight(1f))
                IconButton(Glyphs.Search, { model.go(Route.Search) })
                sortsFor[tab]?.let { options -> SortMenu(options, sorts.getValue(tab)) { sorts = sorts + (tab to it) } }
                IconButton(Glyphs.Settings, { model.go(Route.Settings) })
            }
        }
        if (library == null) {
            item {
                // The saved library is ready in a moment; only the first scan takes long enough to mention.
                var slow by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { delay(600); slow = true }
                if (slow) Empty("Reading your music…", null)
            }
            return@LazyColumn
        }
        if (library.songs.isEmpty() && tab != Tab.Playlists) {
            item { Empty("No music on this phone yet", "Tide shows every song Android can see. Short clips and hidden folders are left out; change that in Settings.") }
            return@LazyColumn
        }
        when (tab) {
            Tab.Songs -> songs(model, library, sorts.getValue(Tab.Songs), now)
            Tab.Albums -> albums(model, library, sorts.getValue(Tab.Albums))
            Tab.Artists -> artists(model, library, sorts.getValue(Tab.Artists))
            Tab.Playlists -> playlists(model, playlists)
            Tab.Folders -> folders(model, library)
        }
    }
}

@Composable
private fun SortMenu(options: List<Sort>, current: Sort, onPick: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(Glyphs.Sort, { open = true })
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(20.dp), containerColor = p.surface) {
            options.forEach { option ->
                Row(
                    Modifier.width(200.dp).clickable { onPick(option); open = false }.padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(option.label, color = if (option == current) p.fg else p.soft, modifier = Modifier.weight(1f))
                    if (option == current) Glyph(Glyphs.Check, p.accent, 18.dp)
                }
            }
        }
    }
}

/** Search across the whole library, from the search button on any page. */
@Composable
fun SearchScreen(model: AppModel, library: Library?, playlists: List<PlaylistView>, now: NowState) {
    var query by model::libraryQuery
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomInset.current)) {
        item(key = "header") {
            Row(Modifier.statusBarsPadding().padding(start = 10.dp, end = 20.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Glyphs.Back, { model.back() }, iconSize = 24.dp)
                Spacer(Modifier.width(6.dp))
                Field(
                    query, { query = it }, "Songs, artists, albums", Modifier.weight(1f), glyph = Glyphs.Search, focus = focus,
                    trailing = { if (query.isNotEmpty()) IconButton(Glyphs.Close, { query = "" }, tint = p.muted, size = 36.dp, iconSize = 18.dp) },
                )
            }
        }
        if (library != null && query.isNotBlank()) searchResults(model, library, playlists, query, now)
    }
}

/** The floating bar that switches between the library's pages. */
@Composable
fun TabBar(model: AppModel, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 10.dp).height(62.dp)
            .shadow(if (p.dark) 18.dp else 10.dp, RoundedCornerShape(Shape.radius), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(Shape.radius)).background(p.surface).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { tab ->
            val selected = tab == model.libraryTab
            val tint by animateColorAsState(if (selected) p.fg else p.muted, label = "tab tint")
            val pill by animateColorAsState(if (selected) p.faint else Color.Transparent, label = "tab pill")
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) { model.openTab(tab) }
                    .semantics { role = Role.Tab; this.selected = selected },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.width(46.dp).height(28.dp).clip(CircleShape).background(pill), contentAlignment = Alignment.Center) {
                    Glyph(tab.glyph, tint, 21.dp)
                }
                Text(tab.name, style = Type.tiny.copy(fontSize = 11.sp), color = tint, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun Empty(title: String, body: String?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(Glyphs.Note, p.muted, 36.dp)
        Text(title, style = Type.heading, modifier = Modifier.padding(top = 16.dp))
        body?.let { Text(it, color = p.muted, style = Type.small, modifier = Modifier.padding(top = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
}

private fun LazyListScope.songs(model: AppModel, library: Library, sort: Sort, now: NowState) {
    val sorted = when (sort) {
        Sort.Artist -> library.songs.sortedWith(compareBy({ Library.sortKey(it.artistLine) }, { Library.sortKey(it.album) }, { it.disc }, { it.track }))
        Sort.Added -> library.songs.sortedByDescending { it.dateAdded }
        else -> library.songs
    }
    item(key = "shuffle") {
        Row(
            Modifier.fillMaxWidth().clickable { model.play(sorted, shuffle = true, from = "Library") }.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(p.surface), contentAlignment = Alignment.Center) { Glyph(Glyphs.Shuffle, p.fg, 18.dp) }
            Spacer(Modifier.width(10.dp))
            Text("Shuffle ${count(sorted.size, "song")}", color = p.soft, style = Type.body.copy(fontSize = 14.sp), modifier = Modifier.weight(1f))
            Text(sort.label, color = p.muted, style = Type.small)
        }
    }
    items(sorted, key = { it.id }) { song ->
        SongRow(
            song, now.song?.id == song.id, now.isPlaying,
            onClick = { model.play(sorted, sorted.indexOf(song), from = "Library") },
            onMore = { model.sheet = Sheet.SongMenu(song) },
        )
    }
}

private fun LazyListScope.albums(model: AppModel, library: Library, sort: Sort) {
    val sorted = when (sort) {
        Sort.Artist -> library.albums.sortedWith(compareBy({ Library.sortKey(it.artist) }, { -it.year }))
        Sort.Year -> library.albums.sortedByDescending { it.year }
        Sort.Added -> library.albums.sortedByDescending { it.dateAdded }
        else -> library.albums
    }
    if (sort == Sort.Title && library.albums.size > 8) {
        item(key = "recent-label") { SectionLabel("Recently added") }
        item(key = "recent") {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(library.albums.sortedByDescending { it.dateAdded }.take(10), key = { it.key }) { album ->
                    AlbumTile(album, Modifier.width(140.dp)) { model.go(Route.Album(album.key)) }
                }
            }
        }
        item(key = "all-label") { SectionLabel("All albums") }
    }
    items(sorted.chunked(2), key = { row -> row.first().key }) { row ->
        Row(Modifier.padding(horizontal = 20.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { album -> AlbumTile(album, Modifier.weight(1f)) { model.go(Route.Album(album.key)) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
fun AlbumTile(album: Album, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onClick)) {
        Art(album.cover, Modifier.fillMaxWidth().aspectRatio(1f), Shape.tile)
        Text(album.title, style = Type.body.copy(fontSize = Type.body.fontSize * 0.94f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(if (album.isSingle) "Single · ${album.artist}" else album.artist, style = Type.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun LazyListScope.artists(model: AppModel, library: Library, sort: Sort) {
    val sorted = if (sort == Sort.Count) library.artists.sortedByDescending { it.songs.size } else library.artists
    item { Spacer(Modifier.height(6.dp)) }
    items(sorted, key = { it.key }) { artist -> ArtistRow(artist) { model.go(Route.Artist(artist.key)) } }
}

@Composable
private fun ArtistRow(artist: Artist, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(artist.albums.firstOrNull()?.cover ?: artist.songs.first(), Modifier.size(52.dp), radius = 26.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(artist.albums.count { !it.isSingle }.takeIf { it > 0 }?.let { count(it, "album") }, count(artist.songs.size, "song")).joinToString(" · "),
                style = Type.small, color = p.muted,
            )
        }
    }
}

private fun LazyListScope.playlists(model: AppModel, playlists: List<PlaylistView>) {
    item(key = "playlist-actions") {
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("New playlist", { model.sheet = Sheet.NewPlaylist }, Modifier.weight(1f), glyph = Glyphs.Add)
            Pill("From Spotify", { model.go(Route.Import()) }, Modifier.weight(1f), glyph = Glyphs.Link)
        }
    }
    items(playlists, key = { it.row.id }) { list -> PlaylistRowView(list) { model.go(Route.Playlist(list.row.id)) } }
}

@Composable
fun PlaylistRowView(list: PlaylistView, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (list.isLiked) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(Shape.art)).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(LikedGradient.light, LikedGradient.deep))), contentAlignment = Alignment.Center) {
                Glyph(Glyphs.Heart, androidx.compose.ui.graphics.Color.White, 22.dp, filled = true)
            }
        } else {
            RemoteArt(list.row.coverUrl, list.songs.firstOrNull(), "playlist:${list.row.id}", Modifier.size(52.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(list.row.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val missing = if (list.missing > 0) " · ${list.missing} not on phone" else ""
            Text(count(list.entries.size, "song") + missing, style = Type.small, color = p.muted, maxLines = 1)
        }
    }
}

private fun LazyListScope.folders(model: AppModel, library: Library) {
    item { Spacer(Modifier.height(6.dp)) }
    items(library.folders, key = { it.path }) { folder ->
        Row(Modifier.fillMaxWidth().clickable { model.go(Route.Folder(folder.path)) }.padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(Shape.art)).background(p.surface), contentAlignment = Alignment.Center) { Glyph(Glyphs.Folder, p.soft, 22.dp) }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${count(folder.songs.size, "song")} · ${folder.path.trimEnd('/')}", style = Type.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(Glyphs.Hide, {
                model.repo.hideFolder(folder.path)
                model.toast = "Hid ${folder.name}. Show it again in Settings."
            }, tint = p.muted, size = 36.dp, iconSize = 20.dp)
        }
    }
}

private fun LazyListScope.searchResults(model: AppModel, library: Library, playlists: List<PlaylistView>, query: String, now: NowState) {
    val q = Tags.key(query)
    val songs = library.songs.filter { Tags.key(it.title).contains(q) || Tags.key(it.artistLine).contains(q) || Tags.key(it.album).contains(q) }
    val artists = library.artists.filter { Tags.key(it.name).contains(q) }.take(6)
    val albums = library.albums.filter { !it.isSingle && (Tags.key(it.title).contains(q) || Tags.key(it.artist).contains(q)) }.take(10)
    val lists = playlists.filter { Tags.key(it.row.name).contains(q) }
    if (songs.isEmpty() && artists.isEmpty() && albums.isEmpty() && lists.isEmpty()) {
        item { Empty("Nothing matches \"$query\"", null) }
        return
    }
    if (artists.isNotEmpty()) {
        item { SectionLabel("Artists") }
        items(artists, key = { "a:" + it.key }) { ArtistRow(it) { model.go(Route.Artist(it.key)) } }
    }
    if (albums.isNotEmpty()) {
        item { SectionLabel("Albums") }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(albums, key = { it.key }) { album -> AlbumTile(album, Modifier.width(130.dp)) { model.go(Route.Album(album.key)) } }
            }
        }
    }
    if (lists.isNotEmpty()) {
        item { SectionLabel("Playlists") }
        items(lists, key = { "p:" + it.row.id }) { PlaylistRowView(it) { model.go(Route.Playlist(it.row.id)) } }
    }
    if (songs.isNotEmpty()) {
        item { SectionLabel("Songs") }
        items(songs.take(60), key = { "s:" + it.id }) { song ->
            SongRow(song, now.song?.id == song.id, now.isPlaying, onClick = { model.play(listOf(song) + songs.filter { it.id != song.id }.take(49), from = "Search") }, onMore = { model.sheet = Sheet.SongMenu(song) })
        }
    }
}

/** The blue gradient behind the Liked playlist's art, and the colour of a delete warning. */
object LikedGradient {
    val light = androidx.compose.ui.graphics.Color(0xFFD3FBFF)
    val deep = androidx.compose.ui.graphics.Color(0xFF0088FF)
}

