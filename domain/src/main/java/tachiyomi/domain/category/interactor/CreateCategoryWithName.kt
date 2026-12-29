package tachiyomi.domain.category.interactor

import dev.zacsweers.metro.Inject
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.library.service.LibraryPreferences

@Inject
class CreateCategoryWithName(
    private val categoryRepository: CategoryRepository,
    private val preferences: LibraryPreferences,
) {

    private val initialFlags: Long
        get() {
            val sort = preferences.sortingMode.get()
            return sort.type.flag or sort.direction.flag
        }

    suspend fun await(name: String): Result {
        // Ronda-2 P1: names are lookup keys elsewhere (backup restore resolves
        // categories BY name), so a blank or duplicate name is refused here
        // instead of silently corrupting those maps later.
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return Result.InternalError(IllegalArgumentException("Category name is blank"))
        }
        return try {
            val duplicate = categoryRepository.getAll().any { it.name.equals(trimmed, ignoreCase = true) }
            if (duplicate) {
                return Result.InternalError(IllegalArgumentException("Category name already exists: $trimmed"))
            }
            categoryRepository.insert(NewCategory(name = trimmed, flags = initialFlags))
            Result.Success
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            Result.InternalError(e)
        }
    }

    sealed interface Result {
        data object Success : Result
        data class InternalError(val error: Throwable) : Result
    }
}
