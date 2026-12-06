package com.mytube.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.NorthWest
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytube.app.data.extractor.SearchFilter
import com.mytube.app.domain.ContentItem
import com.mytube.app.domain.VideoItem
import com.mytube.app.ui.components.ContentItemView
import com.mytube.app.ui.components.FullScreenError
import com.mytube.app.ui.components.LoadMoreFooter
import com.mytube.app.ui.components.LoadingView
import com.mytube.app.ui.components.OnNearEnd

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpen: (ContentItem) -> Unit,
    onVideoMore: (VideoItem) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val submitted by viewModel.submitted.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val correction by viewModel.correction.collectAsStateWithLifecycle()
    val state by viewModel.results.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    listState.OnNearEnd { if (state.canLoadMore) viewModel.loadMore() }

    LaunchedEffect(Unit) { if (submitted == null) focus.requestFocus() }

    fun submit(text: String) {
        keyboard?.hide()
        viewModel.submit(text)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                title = {
                    TextField(
                        value = query,
                        onValueChange = viewModel::onQueryChange,
                        placeholder = { Text("Search YouTube") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit(query) }),
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onQueryChange(""); focus.requestFocus() }) {
                                    Icon(Icons.Default.Close, "Clear")
                                }
                            }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (submitted == null) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(suggestions) { suggestion ->
                        Row(
                            Modifier.fillMaxWidth().clickable { submit(suggestion) }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(suggestion, Modifier.weight(1f).padding(horizontal = 16.dp))
                            IconButton(onClick = { viewModel.onQueryChange(suggestion); focus.requestFocus() }) {
                                Icon(Icons.Outlined.NorthWest, "Use suggestion", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    items(SearchFilter.entries) { f ->
                        FilterChip(
                            selected = f == filter,
                            onClick = { viewModel.setFilter(f) },
                            label = { Text(f.label) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                correction?.let { suggestion ->
                    Text(
                        "Did you mean: $suggestion",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable { submit(suggestion) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                when {
                    state.loading -> LoadingView()
                    state.error != null -> FullScreenError(state.error!!, viewModel::retry)
                    state.items.isEmpty() -> Text("No results", Modifier.padding(24.dp).width(200.dp))
                    else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(state.items, key = { it.url }) { item ->
                            ContentItemView(item, onOpen = onOpen, onVideoMore = onVideoMore)
                        }
                        item { LoadMoreFooter(state.loadingMore, state.loadMoreError, viewModel::retryMore) }
                    }
                }
            }
        }
    }
}
