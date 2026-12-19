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

    /**
     * "Auto" for a manual expense: the category from its name, offline — my rule for that name, the
     * product dictionary, then the shop dictionary ("Pietra Pizzeria" → Restaurants). Null: leave it to
     * automatic categorisation (shared catalog, AI) after saving.
     */
    suspend fun guessByName(name: String): Long? {
        val trimmed = name.trim().ifEmpty { return null }
        categorizeDao.ruleFor(dev.anton.finance.fiscal.ItemNames.normalize(trimmed))?.let { return it }
        dev.anton.finance.autocat.ProductDictionary.keyFor(trimmed)?.let { key -> categorizeDao.categoryByKey(key)?.let { return it } }
        dev.anton.finance.wallet.MerchantCategories.guessName(trimmed)?.let { categorizeDao.categoryByName(it)?.let { id -> return id } }
        return null
    }

    /** Items and rules of the deleted category move to [moveTo]. */
    suspend fun delete(id: Long, moveTo: Long) = categoryDao.delete(id, moveTo)

    suspend fun setItemCategory(itemId: Long, categoryId: Long) {
        categorizeDao.setItemCategory(itemId, categoryId, System.currentTimeMillis())
        runCatching { onManual(itemId, null, categoryId) }
    }

    suspend fun setNotMine(itemId: Long, notMine: Boolean) = categorizeDao.setNotMine(itemId, notMine)
    suspend fun notMineByName(normalizedName: String) = categorizeDao.notMineByName(normalizedName)

    suspend fun categorizeName(normalizedName: String, categoryId: Long) {
        categorizeDao.categorizeName(normalizedName, categoryId, System.currentTimeMillis())
        runCatching { onManual(null, normalizedName, categoryId) }
    }

    fun observeUncategorized(): Flow<List<UncategorizedName>> = categorizeDao.observeUncategorized()
    fun observeUncategorizedCount(): Flow<Int> = categorizeDao.observeUncategorizedCount()
    fun observeRules(): Flow<List<RuleWithCategory>> = categorizeDao.observeRules()
    suspend fun deleteRule(id: Long) = categorizeDao.deleteRule(id)
}
