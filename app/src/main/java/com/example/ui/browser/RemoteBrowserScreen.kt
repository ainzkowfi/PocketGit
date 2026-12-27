package com.example.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.ClipboardManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.TimeFormatter
import com.example.core.security.CredentialVault
import com.example.core.security.RemoteProviderType
import com.example.core.security.SavedCredential
import com.example.data.remote.RemoteHostApiClient
import com.example.data.remote.RemoteRepoCache
import com.example.domain.model.GitResult
import com.example.domain.model.RemoteRepoItem
import com.example.ui.components.BranchPill
import com.example.ui.components.ShimmerSkeletonList
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteBrowserScreen(
    credentials: List<SavedCredential>,
    vault: CredentialVault,
    apiClient: RemoteHostApiClient,
    repoCache: RemoteRepoCache,
    onCloneRemoteRepo: (RemoteRepoItem, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(RemoteProviderType.GITHUB) }
    var selectedCredId by remember { mutableStateOf<String?>(null) }
    var visibilityFilter by remember { mutableStateOf("all") }
    var searchQuery by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<RemoteRepoItem>>(emptyList()) }
    var newlyAddedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var cachedAtMs by remember { mutableStateOf<Long?>(null) }
    var liveNotice by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf(1) }
    var canLoadMore by remember { mutableStateOf(false) }
    var showAddTokenDialog by remember { mutableStateOf(false) }

    val matchingCreds = remember(credentials, provider) {
        credentials.filter { it.providerType == provider }
    }

    // Instant client-side filtering over cached + live entries
    val displayedRepos = remember(repos, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) repos else repos.filter {
            it.fullName.lowercase().contains(q) ||
                it.name.lowercase().contains(q) ||
                it.description.lowercase().contains(q) ||
                (it.language?.lowercase()?.contains(q) == true)
        }
    }

    LaunchedEffect(matchingCreds) {
        if (selectedCredId == null || matchingCreds.none { it.id == selectedCredId }) {
            selectedCredId = matchingCreds.firstOrNull()?.id
        }
    }

    fun loadRepos(reset: Boolean, backgroundRefresh: Boolean = false) {
        val targetProvider = provider
        val targetFilter = visibilityFilter
        val cred = matchingCreds.firstOrNull { it.id == selectedCredId } ?: return
        val targetCredId = cred.id
        val existingSnapshot = repos
        scope.launch {
            if (backgroundRefresh || existingSnapshot.isNotEmpty()) {
                isRefreshing = true
            } else {
                isLoading = true
            }
            errorMessage = null
            val targetPage = if (reset) 1 else page + 1
            val token = vault.getToken(targetCredId)
            if (token.isNullOrBlank()) {
                if (selectedCredId == targetCredId && provider == targetProvider && visibilityFilter == targetFilter) {
                    isLoading = false
                    isRefreshing = false
                    errorMessage = "Could not decrypt token. Please add it again."
                }
                return@launch
            }
            when (
                val res = apiClient.fetchRepositories(
                    provider = targetProvider,
                    host = cred.host,
                    token = token,
                    searchQuery = if (reset && backgroundRefresh) "" else searchQuery,
                    visibilityFilter = targetFilter,
                    page = targetPage,
                )
            ) {
                is GitResult.Success -> {
                    if (selectedCredId != targetCredId || provider != targetProvider || visibilityFilter != targetFilter) {
                        return@launch
                    }
                    val moreAvailable = res.data.size >= 50
                    // Merge live into cache only when not using a narrowed search query
                    if (searchQuery.isBlank() || backgroundRefresh) {
                        val merged = repoCache.mergeAndSave(
                            provider = targetProvider,
                            credId = targetCredId,
                            visibilityFilter = targetFilter,
                            existingItems = repos,
                            incomingItems = res.data,
                            isFirstPage = reset,
                            canLoadMore = moreAvailable,
                            lastPage = targetPage,
                        )
                        repos = merged.merged
                        cachedAtMs = merged.cachedAtEpochMs
                        if (merged.newlyAddedIds.isNotEmpty()) {
                            newlyAddedIds = if (reset && repos.size == merged.newlyAddedIds.size) {
                                emptySet()
                            } else {
                                newlyAddedIds + merged.newlyAddedIds
                            }
                            if (backgroundRefresh || !reset) {
                                val count = merged.newlyAddedIds.size
                                liveNotice = "+$count new ${if (count == 1) "repo" else "repos"} added live"
                            }
                        } else if (backgroundRefresh) {
                            liveNotice = "Up to date"
                        }
                    } else {
                        // Also add searched matches live into the current cached pool so they're cloneable anytime
                        val merged = repoCache.mergeAndSave(
                            provider = targetProvider,
                            credId = targetCredId,
                            visibilityFilter = targetFilter,
                            existingItems = repos,
                            incomingItems = res.data,
                            isFirstPage = false,
                            canLoadMore = canLoadMore,
                            lastPage = page,
                        )
                        repos = merged.merged
                        cachedAtMs = merged.cachedAtEpochMs
                        if (merged.newlyAddedIds.isNotEmpty()) {
                            newlyAddedIds = newlyAddedIds + merged.newlyAddedIds
                        }
                    }
                    page = targetPage
                    canLoadMore = moreAvailable
                }
                is GitResult.Failure -> {
                    if (selectedCredId != targetCredId || provider != targetProvider || visibilityFilter != targetFilter) {
                        return@launch
                    }
                    if (repos.isEmpty()) {
                        errorMessage = res.error.message
                    } else {
                        liveNotice = "Showing cached list (offline)"
                    }
                }
            }
            isLoading = false
            isRefreshing = false
        }
    }

    LaunchedEffect(selectedCredId, visibilityFilter, provider) {
        val credId = selectedCredId
        if (credId != null && matchingCreds.any { it.id == credId }) {
            newlyAddedIds = emptySet()
            liveNotice = null
            errorMessage = null
            // 1) Serve cached list instantaneously
            val cached = repoCache.read(provider, credId, visibilityFilter)
            if (cached != null && cached.items.isNotEmpty()) {
                repos = cached.items
                cachedAtMs = cached.cachedAtEpochMs
                canLoadMore = cached.canLoadMore
                page = cached.lastPage
                isLoading = false
                // 2) Quietly sync newest entries live in the background
                loadRepos(reset = true, backgroundRefresh = true)
            } else {
                repos = emptyList()
                cachedAtMs = null
                loadRepos(reset = true, backgroundRefresh = false)
            }
        } else {
            repos = emptyList()
            cachedAtMs = null
            errorMessage = null
            liveNotice = null
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Browse Remotes", style = MaterialTheme.typography.headlineSmall) },
            actions = {
                if (matchingCreds.isNotEmpty()) {
                    IconButton(
                        onClick = { showAddTokenDialog = true },
                        modifier = Modifier.testTag("browser_add_token_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Connect account token")
                    }
                }
                if (selectedCredId != null) {
                    IconButton(onClick = { loadRepos(reset = true) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh repositories")
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = provider == RemoteProviderType.GITHUB,
                    onClick = { provider = RemoteProviderType.GITHUB },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) {
                    Text("GitHub")
                }
                SegmentedButton(
                    selected = provider == RemoteProviderType.GITLAB,
                    onClick = { provider = RemoteProviderType.GITLAB },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) {
                    Text("GitLab")
                }
            }

            if (matchingCreds.isEmpty()) {
                ConnectAccountCard(
                    provider = provider,
                    onConnect = { showAddTokenDialog = true },
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    matchingCreds.forEach { cred ->
                        FilterChip(
                            selected = selectedCredId == cred.id,
                            onClick = { selectedCredId = cred.id },
                            label = { Text(cred.label) },
                            leadingIcon = { Icon(Icons.Rounded.Key, null, modifier = Modifier.size(15.dp)) },
                        )
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search ${provider.displayName} repositories…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        TextButton(onClick = { loadRepos(reset = true) }) {
                            Text("Go")
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("browser_search_input"),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("all" to "All", "private" to "Private", "public" to "Public", "starred" to "Starred").forEach { (key, label) ->
                        FilterChip(
                            selected = visibilityFilter == key,
                            onClick = { visibilityFilter = key },
                            label = { Text(label) },
                        )
                    }
                }

                // Subtle cache & live-sync status row
                if (repos.isNotEmpty() || isRefreshing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val cacheLabel = buildString {
                            append("${displayedRepos.size}")
                            if (searchQuery.isNotBlank() && displayedRepos.size != repos.size) {
                                append(" of ${repos.size}")
                            }
                            append(" repos")
                            cachedAtMs?.let { ts -> append(" · cached ${TimeFormatter.relative(ts)}") }
                        }
                        Text(
                            text = cacheLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (isRefreshing) {
                            Text(
                                text = "Syncing live…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else if (!liveNotice.isNullOrBlank()) {
                            Text(
                                text = liveNotice!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (liveNotice!!.startsWith("+")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (isRefreshing) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (isLoading && repos.isEmpty()) {
            ShimmerSkeletonList(count = 6)
        } else if (errorMessage != null && repos.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(errorMessage!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(onClick = { loadRepos(reset = true) }) {
                    Text("Retry")
                }
            }
        } else if (matchingCreds.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(displayedRepos, key = { it.id }) { item ->
                    RemoteRepoCard(
                        item = item,
                        isNew = item.id in newlyAddedIds,
                        onClone = { selectedCredId?.let { cid -> onCloneRemoteRepo(item, cid) } },
                        modifier = Modifier.animateItem(),
                    )
                }
                if (canLoadMore && searchQuery.isBlank()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            FilledTonalButton(
                                onClick = { loadRepos(reset = false) },
                                enabled = !isLoading && !isRefreshing,
                            ) {
                                if (isRefreshing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("Load more")
                                }
                            }
                        }
                    }
                }
                if (displayedRepos.isEmpty() && !isLoading && !isRefreshing) {
                    item {
                        Text(
                            if (searchQuery.isNotBlank()) "No cached repos match \"$searchQuery\". Tap Go to search remotely."
                            else "No repositories found for this filter.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }
    }

    if (showAddTokenDialog) {
        AddTokenDialog(
            initialProvider = provider,
            apiClient = apiClient,
            vault = vault,
            onDismiss = { showAddTokenDialog = false },
            onSaved = { saved ->
                provider = saved.providerType
                selectedCredId = saved.id
                showAddTokenDialog = false
            },
        )
    }
}

@Composable
private fun ConnectAccountCard(
    provider: RemoteProviderType,
    onConnect: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Text("Connect your ${provider.displayName} account", style = MaterialTheme.typography.titleLarge)
            Text(
                "Add a Personal Access Token (encrypted locally with Android Keystore) to browse private & public repos and clone with one tap.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onConnect,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("connect_provider_token_button"),
            ) {
                Text("Add ${provider.displayName} PAT")
            }
        }
    }
}

@Composable
private fun RemoteRepoCard(
    item: RemoteRepoItem,
    isNew: Boolean = false,
    onClone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (isNew) 1.2.dp else 0.8.dp,
                color = if (isNew) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp),
            ),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (item.isPrivate) Icons.Rounded.Lock else Icons.Rounded.Public,
                        contentDescription = if (item.isPrivate) "Private" else "Public",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = item.fullName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isNew) {
                        Text(
                            text = "NEW",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                if (item.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = item.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BranchPill(label = item.defaultBranch)
                    if (!item.language.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.tertiary),
                            )
                            Text(item.language, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Star, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text("${item.stars}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val updatedLabel = TimeFormatter.isoTimestampWithGap(item.updatedAtIso)
                if (updatedLabel != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "Updated $updatedLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            FilledTonalButton(
                onClick = onClone,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("clone_remote_${item.id}"),
            ) {
                Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Clone")
            }
        }
    }
}

@Composable
fun AddTokenDialog(
    initialProvider: RemoteProviderType,
    apiClient: RemoteHostApiClient,
    vault: CredentialVault,
    onDismiss: () -> Unit,
    onSaved: (SavedCredential) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(initialProvider) }
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf(initialProvider.defaultHost) }
    var token by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Personal Access Token") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RemoteProviderType.entries.forEach { p ->
                        FilterChip(
                            selected = provider == p,
                            onClick = {
                                provider = p
                                host = p.defaultHost
                            },
                            label = { Text(p.displayName) },
                        )
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label (optional)") },
                    placeholder = { Text("My ${provider.displayName}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Host") },
                    placeholder = { Text(provider.defaultHost.ifEmpty { "git.example.com" }) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it; statusMsg = null },
                    label = { Text("Token (PAT)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                                if (clipText.isNotEmpty()) {
                                    token = clipText
                                    statusMsg = null
                                } else {
                                    statusMsg = "Clipboard is empty."
                                    statusIsError = true
                                }
                            },
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste token")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_pat_input"),
                )
                if (statusMsg != null) {
                    Text(
                        text = statusMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanToken = token.trim()
                    if (cleanToken.isBlank()) {
                        statusMsg = "Enter a token first."
                        statusIsError = true
                        return@Button
                    }
                    scope.launch {
                        testing = true
                        statusMsg = null
                        try {
                            val verify = apiClient.verifyToken(provider, host, cleanToken)
                            if (verify is GitResult.Success || provider == RemoteProviderType.GENERIC) {
                                val hint = (verify as? GitResult.Success)?.data.orEmpty()
                                val saved = vault.saveCredential(
                                    label = label.trim().ifBlank {
                                        if (hint.isNotBlank() && provider != RemoteProviderType.GENERIC) {
                                            "${provider.displayName} (@$hint)"
                                        } else {
                                            provider.displayName
                                        }
                                    },
                                    host = host.trim().ifEmpty { provider.defaultHost },
                                    providerType = provider,
                                    rawToken = cleanToken,
                                    usernameHint = if (provider == RemoteProviderType.GITLAB) "oauth2" else "x-access-token",
                                )
                                onSaved(saved)
                            } else if (verify is GitResult.Failure) {
                                statusMsg = verify.error.message
                                statusIsError = true
                            }
                        } catch (t: Throwable) {
                            statusMsg = "Could not save token: ${t.message ?: "Unknown error"}"
                            statusIsError = true
                        } finally {
                            testing = false
                        }
                    }
                },
                enabled = !testing,
                modifier = Modifier.testTag("dialog_save_pat_button"),
            ) {
                if (testing) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("Verify & Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
