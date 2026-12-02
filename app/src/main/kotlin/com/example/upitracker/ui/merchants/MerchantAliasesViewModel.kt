package com.example.upitracker.ui.merchants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.upitracker.data.repository.TransactionRepository
import com.example.upitracker.domain.merchant.MerchantClusterSuggestion
import com.example.upitracker.domain.merchant.MerchantNormalizer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MerchantAliasGroup(
    val canonicalName: String,
    val aliasKeys: List<String>
)

data class MerchantAliasesUiState(
    val distinctMerchants: List<String> = emptyList(),
    val suggestions: List<MerchantClusterSuggestion> = emptyList(),
    val savedAliasGroups: List<MerchantAliasGroup> = emptyList(),
    val searchQuery: String = "",
    val selectedMerchants: Set<String> = emptySet(),
    val isMerging: Boolean = false
)

class MerchantAliasesViewModel(
    private val repository: TransactionRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _selectedMerchants = MutableStateFlow<Set<String>>(emptySet())
    private val _isMerging = MutableStateFlow(false)
    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    val uiState: StateFlow<MerchantAliasesUiState> = combine(
        repository.getDistinctMerchantsFlow(),
        repository.getAllMerchantAliasesFlow(),
        _searchQuery,
        _selectedMerchants,
        _isMerging
    ) { merchants, aliases, query, selected, merging ->
        val cleanedMerchants = merchants
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            .distinct()
            .sortedBy { it.lowercase() }

        val suggestions = MerchantNormalizer.suggestClusters(cleanedMerchants)

        val savedGroups = aliases
            .groupBy { it.canonicalName }
            .entries
            .map { (canonical, groupAliases) ->
                MerchantAliasGroup(
                    canonicalName = canonical,
                    aliasKeys = groupAliases.map { it.aliasKey }.sorted()
                )
            }
            .sortedBy { it.canonicalName.lowercase() }

        MerchantAliasesUiState(
            distinctMerchants = cleanedMerchants,
            suggestions = suggestions,
            savedAliasGroups = savedGroups,
            searchQuery = query,
            selectedMerchants = selected.intersect(cleanedMerchants.toSet()),
            isMerging = merging
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MerchantAliasesUiState()
    )

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun toggleMerchantSelection(merchant: String) {
        val current = _selectedMerchants.value
        _selectedMerchants.value = if (merchant in current) {
            current - merchant
        } else {
            current + merchant
        }
    }

    fun clearSelection() {
        _selectedMerchants.value = emptySet()
    }

    fun mergeSelected(canonicalName: String) {
        val targets = _selectedMerchants.value.toList()
        val cleanName = canonicalName.trim()
        if (targets.isEmpty() || cleanName.isBlank()) return
        mergeMerchantsInternal(targets, cleanName, clearSelectionAfter = true)
    }

    fun acceptSuggestion(variants: List<String>, canonicalName: String) {
        val cleanName = canonicalName.trim()
        if (variants.isEmpty() || cleanName.isBlank()) return
        mergeMerchantsInternal(variants, cleanName, clearSelectionAfter = false)
    }

    fun removeAlias(aliasKey: String) {
        viewModelScope.launch {
            repository.removeMerchantAlias(aliasKey)
            _snackbarMessage.emit("Removed alias rule \"$aliasKey\"")
        }
    }

    private fun mergeMerchantsInternal(
        rawMerchants: List<String>,
        canonicalName: String,
        clearSelectionAfter: Boolean
    ) {
        if (_isMerging.value) return
        viewModelScope.launch {
            _isMerging.value = true
            try {
                val mergedCount = repository.mergeMerchantAliases(rawMerchants, canonicalName)
                if (clearSelectionAfter) {
                    _selectedMerchants.value = emptySet()
                }
                if (mergedCount > 0) {
                    _snackbarMessage.emit(
                        "Merged $mergedCount variant${if (mergedCount != 1) "s" else ""} into \"$canonicalName\""
                    )
                }
            } finally {
                _isMerging.value = false
            }
        }
    }

    companion object {
        fun provideFactory(
            repository: TransactionRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(MerchantAliasesViewModel::class.java)) {
                    return MerchantAliasesViewModel(repository) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
