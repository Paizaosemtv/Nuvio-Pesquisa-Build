package com.nuvio.app.features.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.LocalRippleConfiguration
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.NuvioPosterShape
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.features.catalog.CatalogStateRepository
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.home.canOpenCatalog
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.home.components.HomeCatalogRowSection
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val FolderCoverHeight = 176.dp

@Composable
fun FolderDetailScreen(
    onBack: () -> Unit,
    onCatalogClick: (HomeCatalogSection) -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
) {
    val browseState by FolderDetailRepository.uiState.collectAsState()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    val query = searchText.trim()
    val selectedTab = browseState.selectedTab
    val visibleIndices = if (browseState.viewMode == FolderViewMode.TABBED_GRID && selectedTab?.isAllTab == false) {
        listOf(browseState.selectedTabIndex)
    } else {
        browseState.tabs.indices.filter { !browseState.tabs[it].isAllTab }
    }
    val remoteRepositories = mutableMapOf<Int, CatalogStateRepository>()
    val displayedTabs = if (query.isEmpty()) browseState.tabs else {
        browseState.tabs.mapIndexed { index, tab ->
            val manifestUrl = tab.manifestUrl
            if (tab.supportsSearch && manifestUrl != null && index in visibleIndices) {
                val target = CatalogTarget.Addon(
                    manifestUrl = manifestUrl,
                    contentType = tab.type,
                    catalogId = tab.catalogId,
                    genre = tab.genre,
                    supportsPagination = tab.supportsPagination,
                )
                key(browseState.folder?.id, tab.sourceKey, index, target) {
                    val repository = remember { CatalogStateRepository() }
                    remoteRepositories[index] = repository
                    searchFolderCatalog(tab, repository, target, query)
                }
            } else {
                tab.copy(items = tab.items.filter { it.name.contains(query, ignoreCase = true) })
            }
        }.withCombinedFolderTab()
    }
    val uiState = browseState.copy(
        tabs = displayedTabs,
        isLoading = visibleIndices.any { displayedTabs[it].isLoading } || browseState.isLoading,
    )
    val loadMore = {
        remoteRepositories.values.forEach { it.loadMore() }
        FolderDetailRepository.loadMoreTabs(visibleIndices.filterNot { it in remoteRepositories })
    }
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsState()
    val folder = uiState.folder
    val useNativeNavigation = LocalUseNativeNavigation.current
    val coverImageUrl = folder?.coverImageUrl?.takeIf { it.isNotBlank() }
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val maxHeroHeightPx = with(density) { FolderCoverHeight.toPx() }
    var heroHeightPx by remember(coverImageUrl, maxHeroHeightPx) {
        mutableFloatStateOf(if (coverImageUrl != null) maxHeroHeightPx else 0f)
    }

    val heroScrollConnection = remember(coverImageUrl, maxHeroHeightPx) {
        object : NestedScrollConnection {
            fun consumeHeroDelta(deltaY: Float): Float {
                if (coverImageUrl == null || deltaY == 0f) return 0f
                val previousHeight = heroHeightPx
                val nextHeight = (previousHeight + deltaY).coerceIn(0f, maxHeroHeightPx)
                heroHeightPx = nextHeight
                return nextHeight - previousHeight
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f) return Offset.Zero
                return Offset(x = 0f, y = consumeHeroDelta(available.y))
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f) return Offset.Zero
                return Offset(x = 0f, y = consumeHeroDelta(available.y))
            }
        }
    }

    val heroHeight = with(density) { heroHeightPx.toDp() }
    val heroCollapseFraction = if (coverImageUrl == null || maxHeroHeightPx == 0f) {
        1f
    } else {
        1f - (heroHeightPx / maxHeroHeightPx)
    }
    val contentModifier = if (coverImageUrl != null) {
        Modifier.nestedScroll(heroScrollConnection)
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (coverImageUrl != null && heroHeight > 0.dp) {
            FolderCoverImage(
                imageUrl = coverImageUrl,
                title = folder.title,
                modifier = Modifier.height(heroHeight),
            )
        }

        val searchAction: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            if (folder != null) {
                IconButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchText = ""
                }) {
                    Icon(
                        imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = stringResource(
                            if (searchOpen) Res.string.action_close else Res.string.catalog_search_placeholder,
                        ),
                    )
                }
            }
        }
        if (!useNativeNavigation) {
            NuvioScreenHeader(
                title = folder?.title ?: uiState.collectionTitle,
                modifier = Modifier.padding(horizontal = 16.dp),
                includeStatusBarPadding = coverImageUrl == null,
                topPadding = if (coverImageUrl != null) statusBarTop * heroCollapseFraction else null,
                onBack = onBack,
                actions = searchAction,
            )
        } else if (folder != null) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.End,
                content = searchAction,
            )
        }
        if (searchOpen && folder != null) {
            val focusRequester = remember { FocusRequester() }
            NuvioInputField(
                value = searchText,
                onValueChange = { searchText = it },
                placeholder = stringResource(Res.string.catalog_search_placeholder),
                modifier = Modifier.padding(horizontal = 16.dp).focusRequester(focusRequester),
                trailingContent = if (searchText.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchText = "" }) {
                            Icon(Icons.Rounded.Close, stringResource(Res.string.compose_search_clear))
                        }
                    }
                } else null,
            )
            LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
        }

        if (folder == null && !uiState.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(Res.string.collections_folder_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }

        when (uiState.viewMode) {
            FolderViewMode.TABBED_GRID -> TabbedGridContent(
                uiState = uiState,
                query = query,
                onLoadMore = loadMore,
                watchedKeys = watchedUiState.watchedKeys,
                modifier = Modifier.weight(1f).then(contentModifier),
                onTabSelected = { FolderDetailRepository.selectTab(it) },
                onPosterClick = onPosterClick,
            )
            FolderViewMode.ROWS -> RowsContent(
                uiState = uiState,
                query = query,
                onLoadMore = loadMore,
                watchedKeys = watchedUiState.watchedKeys,
                modifier = Modifier.weight(1f).then(contentModifier),
                onCatalogClick = onCatalogClick,
                onPosterClick = onPosterClick,
            )
            FolderViewMode.FOLLOW_LAYOUT -> RowsContent(
                uiState = uiState,
                query = query,
                onLoadMore = loadMore,
                watchedKeys = watchedUiState.watchedKeys,
                modifier = Modifier.weight(1f).then(contentModifier),
                onCatalogClick = onCatalogClick,
                onPosterClick = onPosterClick,
            )
        }
    }
}

@Composable
private fun searchFolderCatalog(
    tab: FolderTab,
    repository: CatalogStateRepository,
    target: CatalogTarget.Addon,
    query: String,
): FolderTab {
    val result by repository.uiState.collectAsState()
    var submitted by remember(repository) { mutableStateOf("") }
    DisposableEffect(repository) {
        onDispose { repository.clear() }
    }
    LaunchedEffect(repository, query) {
        delay(300)
        repository.load(target = target, search = query)
        submitted = query
    }
    if (submitted != query) {
        return tab.copy(items = emptyList(), isLoading = true, isLoadingMore = false, nextSkip = null, error = null)
    }
    return tab.copy(
        items = result.items,
        isLoading = result.isLoading && result.items.isEmpty(),
        isLoadingMore = result.isLoading && result.items.isNotEmpty(),
        supportsPagination = result.canLoadMore,
        nextSkip = result.nextSkip,
        error = result.errorMessage,
    )
}

@Composable
private fun FolderCoverImage(
    imageUrl: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    AsyncImage(
        model = imageUrl,
        contentDescription = title,
        modifier = modifier
            .fillMaxWidth()
            .height(FolderCoverHeight),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun TabbedGridContent(
    uiState: FolderDetailUiState,
    query: String,
    onLoadMore: () -> Unit,
    watchedKeys: Set<String>,
    modifier: Modifier = Modifier,
    onTabSelected: (Int) -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
) {
    val gridState = rememberLazyGridState()

    LaunchedEffect(query) {
        if (query.isNotEmpty()) gridState.scrollToItem(0)
    }

    LaunchedEffect(gridState, query, uiState.selectedTabIndex, uiState.selectedTabCanLoadMore, uiState.selectedTabIsLoadingMore) {
        if (query.isNotEmpty()) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo }
            .map { layoutInfo ->
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible >= layoutInfo.totalItemsCount - 6
            }
            .distinctUntilChanged()
            .filter { it && uiState.selectedTabCanLoadMore && !uiState.selectedTabIsLoadingMore }
            .collect {
                onLoadMore()
            }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (uiState.tabs.size > 1) {
            CompositionLocalProvider(LocalRippleConfiguration provides null) {
                ScrollableTabRow(
                    selectedTabIndex = uiState.selectedTabIndex,
                    modifier = Modifier.fillMaxWidth(),
                    edgePadding = 16.dp,
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    divider = {},
                ) {
                    uiState.tabs.forEachIndexed { index, tab ->
                        Tab(
                            selected = index == uiState.selectedTabIndex,
                            onClick = { onTabSelected(index) },
                            text = {
                                Text(
                                    text = if (tab.isAllTab) {
                                        stringResource(Res.string.collections_tab_all)
                                    } else {
                                        tab.label
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val selectedTab = uiState.selectedTab
        if (selectedTab == null) {
            if (uiState.isLoading) LoadingIndicator() else EmptyMessage()
            return
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val columns = remember(maxWidth) { folderDetailGridColumnsForWidth(maxWidth) }

            when {
                selectedTab.isLoading && selectedTab.items.isEmpty() -> LoadingIndicator()
                selectedTab.error != null && selectedTab.items.isEmpty() -> ErrorMessage(selectedTab.error)
                selectedTab.items.isEmpty() -> Column {
                    if (query.isNotEmpty() && uiState.selectedTabCanLoadMore) {
                        FolderSearchLoadMore(onLoadMore)
                    }
                    EmptyMessage(isSearching = query.isNotEmpty())
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = nuvioSafeBottomPadding(18.dp),
                        ),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(
                            items = selectedTab.items.withDuplicateSafeLazyKeys { item -> item.stableKey() },
                            key = { item -> item.lazyKey },
                        ) { keyedItem ->
                            val item = keyedItem.value
                            NuvioPosterCard(
                                title = item.name,
                                imageUrl = item.poster,
                                fallbackImageUrl = item.rawPosterUrl,
                                shape = NuvioPosterShape.Poster,
                                detailLine = item.releaseInfo,
                                isWatched = WatchingState.isPosterWatched(
                                    watchedKeys = watchedKeys,
                                    item = item,
                                ),
                                onClick = { onPosterClick(item) },
                            )
                        }

                        if (query.isNotEmpty() && uiState.selectedTabCanLoadMore && !uiState.selectedTabIsLoadingMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) { FolderSearchLoadMore(onLoadMore) }
                        }
                        if (uiState.selectedTabIsLoadingMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                PaginationLoadingFooter()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowsContent(
    uiState: FolderDetailUiState,
    query: String,
    onLoadMore: () -> Unit,
    watchedKeys: Set<String>,
    modifier: Modifier = Modifier,
    onCatalogClick: (HomeCatalogSection) -> Unit,
    onPosterClick: (MetaPreview) -> Unit,
) {
    val sections = FolderDetailRepository.getCatalogSectionsForRows(uiState)

    if (uiState.isLoading && sections.isEmpty()) {
        LoadingIndicator()
        return
    }

    if (sections.isEmpty() && !uiState.isLoading) {
        val error = uiState.tabs.firstNotNullOfOrNull { it.error }
        Column(modifier = modifier) {
            if (query.isNotEmpty() && uiState.tabs.any { !it.isAllTab && it.canLoadMore }) {
                FolderSearchLoadMore(onLoadMore)
            }
            if (error == null) EmptyMessage(isSearching = query.isNotEmpty()) else ErrorMessage(error)
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            bottom = nuvioSafeBottomPadding(18.dp),
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(
            items = sections.withDuplicateSafeLazyKeys { it.key },
            key = { it.lazyKey },
        ) { keyedSection ->
            val section = keyedSection.value
            HomeCatalogRowSection(
                section = section,
                entries = if (query.isNotEmpty()) section.items else section.items.take(18),
                onViewAllClick = if (query.isEmpty() && section.canOpenCatalog(18)) {
                    { onCatalogClick(section) }
                } else {
                    null
                },
                watchedKeys = watchedKeys,
                onPosterClick = { onPosterClick(it) },
            )
        }
        if (query.isNotEmpty() && uiState.tabs.any { !it.isAllTab && it.canLoadMore && !it.isLoadingMore }) {
            item { FolderSearchLoadMore(onLoadMore) }
        }
    }
}

@Composable
private fun FolderSearchLoadMore(onLoadMore: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = onLoadMore) {
            Text(stringResource(Res.string.catalog_search_load_more))
        }
    }
}

@Composable
private fun PaginationLoadingFooter() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        NuvioLoadingIndicator(
            modifier = Modifier.size(28.dp),
        )
    }
}

private fun folderDetailGridColumnsForWidth(screenWidth: Dp): Int =
    when {
        screenWidth >= 1400.dp -> 7
        screenWidth >= 1200.dp -> 6
        screenWidth >= 1000.dp -> 5
        screenWidth >= 840.dp -> 4
        else -> 3
    }

@Composable
private fun LoadingIndicator() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        NuvioLoadingIndicator(
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun ErrorMessage(error: String) {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = error,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EmptyMessage(isSearching: Boolean = false) {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(
                if (isSearching) Res.string.catalog_search_no_matches else Res.string.collections_folder_empty_items,
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun PosterShape.toNuvioPosterShape(): NuvioPosterShape =
    when (this) {
        PosterShape.Poster -> NuvioPosterShape.Poster
        PosterShape.Square -> NuvioPosterShape.Square
        PosterShape.Landscape -> NuvioPosterShape.Landscape
    }
