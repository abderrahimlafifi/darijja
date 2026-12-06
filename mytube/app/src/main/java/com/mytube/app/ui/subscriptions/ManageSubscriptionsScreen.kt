package com.mytube.app.ui.subscriptions

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.local.SubscriptionEntity
import com.mytube.app.ui.components.Avatar
import com.mytube.app.ui.components.BackTopBar
import com.mytube.app.ui.components.EmptyView
import com.mytube.app.ui.library.ConfirmDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ManageSubscriptionsViewModel @Inject constructor(private val library: LibraryRepository) : ViewModel() {
    val subscriptions: StateFlow<List<SubscriptionEntity>> = library.observeSubscriptions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun unsubscribe(sub: SubscriptionEntity) {
        viewModelScope.launch { library.unsubscribe(sub.url) }
    }
}

@Composable
fun ManageSubscriptionsScreen(
    onBack: () -> Unit,
    onOpenChannel: (String) -> Unit,
    viewModel: ManageSubscriptionsViewModel = hiltViewModel(),
) {
    val subs by viewModel.subscriptions.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<SubscriptionEntity?>(null) }

    Scaffold(topBar = { BackTopBar("Subscriptions (${subs.size})", onBack) }) { padding ->
        if (subs.isEmpty()) {
            EmptyView("No subscriptions", "Channels you subscribe to appear here.", Icons.Outlined.Subscriptions, Modifier.padding(padding))
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(subs, key = { it.channelKey }) { sub ->
                    ListItem(
                        onClick = { onOpenChannel(sub.url) },
                        leadingContent = { Avatar(sub.avatarUrl, 40) },
                        trailingContent = { TextButton(onClick = { confirm = sub }) { Text("Unsubscribe") } },
                    ) { Text(sub.name) }
                }
            }
        }
    }
    confirm?.let { sub ->
        ConfirmDialog(
            title = "Unsubscribe from ${sub.name}?",
            message = "Their videos will no longer appear in your feed.",
            confirmLabel = "Unsubscribe",
            onConfirm = {
                viewModel.unsubscribe(sub)
                confirm = null
            },
            onDismiss = { confirm = null },
        )
    }
}
