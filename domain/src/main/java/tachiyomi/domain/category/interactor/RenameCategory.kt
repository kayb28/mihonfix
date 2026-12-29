package tachiyomi.domain.category.interactor

import dev.zacsweers.metro.Inject
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.repository.CategoryRepository

@Inject
class RenameCategory(
    private val categoryRepository: CategoryRepository,
) {

    suspend fun await(categoryId: Long, name: String): Result {
        // Ronda-2 P1: same guard as creation — no blank names, and no renaming
        // onto another category's name (restore resolves categories by name).
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return Result.InternalError(IllegalArgumentException("Category name is blank"))
        }
        return try {
            val duplicate = categoryRepository.getAll()
                .any { it.id != categoryId && it.name.equals(trimmed, ignoreCase = true) }
            if (duplicate) {
                return Result.InternalError(IllegalArgumentException("Category name already exists: $trimmed"))
            }
            categoryRepository.updateName(categoryId = categoryId, name = trimmed)
            Result.Success
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            Result.InternalError(e)
        }
    }

    suspend fun await(category: Category, name: String) = await(category.id, name)

    sealed interface Result {
        data object Success : Result
        data class InternalError(val error: Throwable) : Result
    }
}
