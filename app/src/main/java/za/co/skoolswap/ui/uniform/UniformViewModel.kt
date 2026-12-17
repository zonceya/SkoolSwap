package za.co.skoolswap.ui.uniform

import androidx.annotation.DrawableRes
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import za.co.skoolswap.R
import za.co.skoolswap.domain.model.UniformCategory
import za.co.skoolswap.domain.repository.FilterRepositoryInterface
import za.co.skoolswap.utils.Result
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UniformViewModel @Inject constructor(
    private val filterRepository: FilterRepositoryInterface
) : ViewModel() {

    private val _categories = MutableLiveData<List<UniformCategory>>()
    val categories: LiveData<List<UniformCategory>> = _categories

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    // The REAL Uniform main category ID from the backend
    private var uniformMainCategoryId: Int = 1

    fun loadUniformCategories(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            if (!forceRefresh) {
                _isLoading.value = true
            }
            _error.value = null

            when (val result = filterRepository.getFilterConfig(1, forceRefresh)) {
                is Result.Success -> {
                    val filterConfig = result.data
                    uniformMainCategoryId = filterConfig.mainCategoryId ?: 1

                    val typeGroup = filterConfig.filterGroups.find { it.id == "type" }

                    val categories = typeGroup?.options
                        ?.filter { option -> option.id in UNIFORM_CATEGORIES.keys }
                        ?.map { option ->
                            UniformCategory(
                                id = option.id,
                                name = option.name,
                                categoryId = uniformMainCategoryId,
                                imageResId = getImageResId(option.id, option.name)
                            )
                        }
                        ?.takeIf { it.isNotEmpty() }
                        ?: getFallbackCategories()

                    _categories.value = categories
                }
                is Result.Error -> {
                    _error.value = result.exception.message
                    if (_categories.value.isNullOrEmpty()) {
                        _categories.value = getFallbackCategories()
                    }
                }
            }
            _isLoading.value = false
        }
    }

    private fun getFallbackCategories(): List<UniformCategory> =
        UNIFORM_CATEGORIES.map { (id, entry) ->
            UniformCategory(id, entry.name, uniformMainCategoryId, entry.imageResId)
        }

    /**
     * Looks up the image by category ID first (reliable), then falls back to
     * matching the name in case the backend sends a new/renamed category.
     */
    @DrawableRes
    private fun getImageResId(categoryId: Int, categoryName: String): Int =
        UNIFORM_CATEGORIES[categoryId]?.imageResId ?: getImageResIdByName(categoryName)

    @DrawableRes
    private fun getImageResIdByName(categoryName: String): Int {
        val name = categoryName.trim().lowercase()
        // Order matters: more specific names are checked before generic ones
        // (e.g. "golf shirt" before "shirt", "sports uniform" before anything else).
        return when {
            "golf" in name -> R.drawable.ic_uniform_golf_shirt
            "sports" in name -> R.drawable.ic_sport_uniform
            "pe kit" in name || name == "pe" -> R.drawable.ic_pe_kit
            "tracksuit" in name -> R.drawable.ic_uniform_tracksuit
            "blazer" in name -> R.drawable.ic_uniform_blazer
            "jacket" in name -> R.drawable.ic_jacket
            "jersey" in name -> R.drawable.ic_uniform_jersey
            "shirt" in name -> R.drawable.ic_uniform_shirt
            "skirt" in name -> R.drawable.ic_uniform_skirt
            "dress" in name -> R.drawable.ic_dress
            "trouser" in name || "pants" in name -> R.drawable.ic_uniform_pants
            "short" in name -> R.drawable.ic_uniform_shorts
            "tie" in name -> R.drawable.ic_uniform_tie
            "sock" in name -> R.drawable.ic_uniform_socks
            "hat" in name || "cap" in name -> R.drawable.ic_uniform_hat
            else -> R.drawable.ic_logo_round
        }
    }

    private data class CategoryEntry(val name: String, @DrawableRes val imageResId: Int)

    companion object {
        /** Single source of truth: one category ID -> one name -> one image. */
        private val UNIFORM_CATEGORIES: Map<Int, CategoryEntry> = linkedMapOf(
            1 to CategoryEntry("Blazer", R.drawable.ic_uniform_blazer),
            2 to CategoryEntry("Jersey", R.drawable.ic_uniform_jersey),
            3 to CategoryEntry("Shirt", R.drawable.ic_uniform_shirt),
            4 to CategoryEntry("Golf Shirt", R.drawable.ic_uniform_golf_shirt),
            5 to CategoryEntry("Skirt", R.drawable.ic_uniform_skirt),
            6 to CategoryEntry("Dress", R.drawable.ic_dress),
            7 to CategoryEntry("Trousers", R.drawable.ic_uniform_pants),
            8 to CategoryEntry("Shorts", R.drawable.ic_uniform_shorts),
            9 to CategoryEntry("Tracksuit", R.drawable.ic_uniform_tracksuit),
            10 to CategoryEntry("PE Kit", R.drawable.ic_pe_kit),
            11 to CategoryEntry("Sports Uniform", R.drawable.ic_sport_uniform),
            12 to CategoryEntry("Tie", R.drawable.ic_uniform_tie),
            13 to CategoryEntry("Socks", R.drawable.ic_uniform_socks),
            14 to CategoryEntry("Hat", R.drawable.ic_uniform_hat),
            15 to CategoryEntry("Jacket", R.drawable.ic_jacket)
        )
    }
}