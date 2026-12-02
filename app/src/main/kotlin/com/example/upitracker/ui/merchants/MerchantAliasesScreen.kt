package com.example.upitracker.ui.merchants

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.upitracker.domain.merchant.MerchantClusterSuggestion
import com.example.upitracker.domain.merchant.MerchantNormalizer
import com.example.upitracker.ui.components.AppCard
import com.example.upitracker.ui.components.EmptyState
import com.example.upitracker.ui.components.SectionHeader
import com.example.upitracker.ui.components.StatusPill
import com.example.upitracker.ui.theme.Dimens

@Composable
fun MerchantAliasesScreen(
    uiState: MerchantAliasesUiState,
    onSearchQueryChange: (String) -> Unit,
    onToggleMerchant: (String) -> Unit,
    onClearSelection: () -> Unit,
    onMergeSelected: (String) -> Unit,
    onAcceptSuggestion: (List<String>, String) -> Unit,
    onRemoveAlias: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var manualTargetName by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(uiState.selectedMerchants) {
        if (uiState.selectedMerchants.isEmpty()) {
            manualTargetName = ""
        } else if (manualTargetName.isBlank() || uiState.selectedMerchants.size == 1) {
            manualTargetName = MerchantNormalizer.suggestCanonicalName(uiState.selectedMerchants.toList())
        }
    }

    val filteredMerchants = remember(uiState.distinctMerchants, uiState.searchQuery) {
        val q = uiState.searchQuery.trim()
        if (q.isEmpty()) {
            uiState.distinctMerchants
        } else {
            uiState.distinctMerchants.filter { it.contains(q, ignoreCase = true) }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Dimens.screenPadding,
            end = Dimens.screenPadding,
            top = Dimens.screenPadding,
            bottom = Dimens.dp24
        ),
        verticalArrangement = Arrangement.spacedBy(Dimens.dp16)
    ) {
        item {
            AppCard(
                modifier = Modifier.fillMaxWidth(),
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)
            ) {
                Row(
                    modifier = Modifier.padding(Dimens.cardPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimens.dp12)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "Merge gateway variations (like ZOMATO and ZOMATO MEDIA PVT) into one clean name. Past transactions update immediately and future SMS or UPI alerts auto-normalize.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        if (uiState.selectedMerchants.isNotEmpty()) {
            item {
                ManualMergeCard(
                    selectedCount = uiState.selectedMerchants.size,
                    targetName = manualTargetName,
                    isMerging = uiState.isMerging,
                    onTargetNameChange = { manualTargetName = it },
                    onClear = onClearSelection,
                    onMerge = { onMergeSelected(manualTargetName) }
                )
            }
        }

        if (uiState.suggestions.isNotEmpty()) {
            item {
                SectionHeader(title = "Suggested Merges (${uiState.suggestions.size})")
            }
            items(
                items = uiState.suggestions,
                key = { "suggestion_${it.suggestedName}_${it.variants.joinToString("_")}" }
            ) { suggestion ->
                SuggestedClusterCard(
                    suggestion = suggestion,
                    isMerging = uiState.isMerging,
                    onMerge = { canonical ->
                        onAcceptSuggestion(suggestion.variants, canonical)
                    }
                )
            }
        }

        if (uiState.savedAliasGroups.isNotEmpty()) {
            item {
                SectionHeader(title = "Saved Alias Rules (${uiState.savedAliasGroups.size})")
            }
            items(
                items = uiState.savedAliasGroups,
                key = { "alias_group_${it.canonicalName}" }
            ) { group ->
                SavedAliasGroupCard(
                    group = group,
                    onRemoveAlias = onRemoveAlias
                )
            }
        }

        item {
            SectionHeader(title = "All Merchants (${uiState.distinctMerchants.size})")
        }

        item {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search merchants to merge or rename") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.defaultMinSize(
                                minWidth = Dimens.minTouchTarget,
                                minHeight = Dimens.minTouchTarget
                            )
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("merchant_aliases_search_input")
            )
        }

        if (filteredMerchants.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.Edit,
                    title = if (uiState.distinctMerchants.isEmpty()) {
                        "No merchants recorded yet"
                    } else {
                        "No merchants match \"${uiState.searchQuery}\""
                    },
                    hint = if (uiState.distinctMerchants.isEmpty()) {
                        "Sync bank SMS or add transactions to start normalizing merchant names."
                    } else {
                        "Try another keyword or clear your search."
                    }
                )
            }
        } else {
            item {
                AppCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        filteredMerchants.forEachIndexed { index, merchant ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                )
                            }
                            val isSelected = merchant in uiState.selectedMerchants
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .clickable { onToggleMerchant(merchant) }
                                    .padding(horizontal = Dimens.dp12, vertical = 6.dp)
                                    .testTag("merchant_select_row_$index"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { onToggleMerchant(merchant) }
                                )
                                Spacer(Modifier.width(Dimens.dp8))
                                Text(
                                    text = merchant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualMergeCard(
    selectedCount: Int,
    targetName: String,
    isMerging: Boolean,
    onTargetNameChange: (String) -> Unit,
    onClear: () -> Unit,
    onMerge: () -> Unit
) {
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("manual_merge_card"),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(Dimens.cardPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$selectedCount selected to unify",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(Dimens.dp8))
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
                ) {
                    Text("Clear", maxLines = 1, softWrap = false)
                }
            }

            Spacer(Modifier.height(Dimens.dp8))

            OutlinedTextField(
                value = targetName,
                onValueChange = onTargetNameChange,
                label = { Text("Unified display name") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("manual_merge_target_input")
            )

            Spacer(Modifier.height(Dimens.dp12))

            Button(
                onClick = onMerge,
                enabled = !isMerging && targetName.trim().isNotEmpty(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = Dimens.minTouchTarget)
                    .testTag("manual_merge_submit_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (selectedCount == 1) "Rename & Save Alias" else "Merge Selected ($selectedCount)")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestedClusterCard(
    suggestion: MerchantClusterSuggestion,
    isMerging: Boolean,
    onMerge: (String) -> Unit
) {
    var displayName by rememberSaveable(suggestion.suggestedName) {
        mutableStateOf(suggestion.suggestedName)
    }

    AppCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(Dimens.cardPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Detected ${suggestion.variants.size} variations",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(Dimens.dp8))
                StatusPill(
                    label = "Auto-group",
                    icon = Icons.Default.Check,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(Dimens.dp8))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                suggestion.variants.forEach { variant ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = variant,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(Dimens.dp12))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.dp8)
            ) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { onMerge(displayName) },
                    enabled = !isMerging && displayName.trim().isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.defaultMinSize(minHeight = Dimens.minTouchTarget)
                ) {
                    Text("Merge")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedAliasGroupCard(
    group: MerchantAliasGroup,
    onRemoveAlias: (String) -> Unit
) {
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(Dimens.cardPadding)) {
            Text(
                text = group.canonicalName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                group.aliasKeys.forEach { aliasKey ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .padding(start = 12.dp, end = 2.dp)
                        ) {
                            Text(
                                text = aliasKey,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            IconButton(
                                onClick = { onRemoveAlias(aliasKey) },
                                modifier = Modifier.defaultMinSize(
                                    minWidth = Dimens.minTouchTarget,
                                    minHeight = Dimens.minTouchTarget
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove alias $aliasKey",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
