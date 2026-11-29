package dev.anton.finance.data

import dev.anton.finance.data.db.CategorizeDao
import dev.anton.finance.data.db.CategoryDao
import dev.anton.finance.data.db.CategoryEntity
import dev.anton.finance.data.db.CategoryWithUsage
import dev.anton.finance.data.db.RuleWithCategory
import dev.anton.finance.data.db.UncategorizedName
import kotlinx.coroutines.flow.Flow

class CategoryRepository(
    private val categoryDao: CategoryDao,
    private val categorizeDao: CategorizeDao,
    private val resetToAuto: suspend (itemId: Long) -> Boolean = { false },
    private val onManual: suspend (itemId: Long?, normalizedName: String?, categoryId: Long) -> Unit = { _, _, _ -> },
) {
    /** "Auto" in the picker: no rule for this name any more; automatic categorisation decides. */
    suspend fun setItemAuto(itemId: Long) = resetToAuto(itemId)

    fun observeByUsage(): Flow<List<CategoryWithUsage>> = categoryDao.observeByUsage()
    fun observeAllForSettings(): Flow<List<CategoryWithUsage>> = categoryDao.observeAllForSettings()

    suspend fun add(name: String, parentId: Long?, icon: String?, color: Long?): Long =
        categoryDao.insert(
            CategoryEntity(
                name = name.trim(), parentId = parentId, icon = icon, color = color,
                position = categoryDao.nextPosition(),
            ),
        )

    suspend fun update(id: Long, name: String, parentId: Long?, icon: String?, color: Long?, archived: Boolean) =
        categoryDao.update(id, name.trim(), parentId, icon, color, archived)

    suspend fun itemCount(id: Long): Int = categoryDao.itemCount(id)

    /** Items and rules of the deleted category move to [moveTo]. */
    suspend fun delete(id: Long, moveTo: Long) = categoryDao.delete(id, moveTo)

    suspend fun setItemCategory(itemId: Long, categoryId: Long) {
        categorizeDao.setItemCategory(itemId, categoryId, System.currentTimeMillis())
        runCatching { onManual(itemId, null, categoryId) }
    }

    suspend fun categorizeName(normalizedName: String, categoryId: Long) {
        categorizeDao.categorizeName(normalizedName, categoryId, System.currentTimeMillis())
        runCatching { onManual(null, normalizedName, categoryId) }
    }

    fun observeUncategorized(): Flow<List<UncategorizedName>> = categorizeDao.observeUncategorized()
    fun observeUncategorizedCount(): Flow<Int> = categorizeDao.observeUncategorizedCount()
    fun observeRules(): Flow<List<RuleWithCategory>> = categorizeDao.observeRules()
    suspend fun deleteRule(id: Long) = categorizeDao.deleteRule(id)
}
