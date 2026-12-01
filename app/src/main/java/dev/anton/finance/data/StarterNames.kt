package dev.anton.finance.data

import androidx.sqlite.db.SupportSQLiteDatabase
import dev.anton.finance.util.SerbianScript
import java.util.Locale

/**
 * Starter category names in every app language, by stable key. When the language changes, a starter
 * category is renamed only if it still has one of its starter names; categories I renamed keep my name.
 */
object StarterNames {
    enum class Lang { EN, RU, SR, SR_LATN }

    /** key -> (English, Russian, Serbian Cyrillic). Serbian Latin is derived exactly from Cyrillic. */
    private val names: Map<String, Triple<String, String, String>> = mapOf(
        "groceries" to Triple("Groceries", "Продукты", "Намирнице"),
        "groceries.meat" to Triple("Meat", "Мясо", "Месо"),
        "groceries.fish_seafood" to Triple("Fish & seafood", "Рыба и морепродукты", "Риба и морски плодови"),
        "groceries.dairy_eggs" to Triple("Dairy & eggs", "Молочное и яйца", "Млечни производи и јаја"),
        "groceries.fruits" to Triple("Fruits", "Фрукты", "Воће"),
        "groceries.vegetables" to Triple("Vegetables", "Овощи", "Поврће"),
        "groceries.bread_bakery" to Triple("Bread & bakery", "Хлеб и выпечка", "Хлеб и пецива"),
        "groceries.sweets_snacks" to Triple("Sweets & snacks", "Сладости и снеки", "Слаткиши и грицкалице"),
        "groceries.drinks" to Triple("Drinks", "Напитки", "Пића"),
        "groceries.alcohol" to Triple("Alcohol", "Алкоголь", "Алкохол"),
        "groceries.grains_pasta" to Triple("Grains & pasta", "Крупы и макароны", "Житарице и тестенине"),
        "groceries.sauces_canned" to Triple("Sauces & canned", "Соусы и консервы", "Сосови и конзерве"),
        "groceries.spices_oils" to Triple("Spices & oils", "Специи и масла", "Зачини и уља"),
        "groceries.frozen_food" to Triple("Frozen food", "Заморозка", "Смрзнута храна"),
        "household_supplies" to Triple("Household supplies", "Хозтовары", "Средства за домаћинство"),
        "household_supplies.cleaning" to Triple("Cleaning", "Уборка", "Чишћење"),
        "household_supplies.paper_disposables" to Triple("Paper & disposables", "Бумага и одноразовое", "Папир и једнократно"),
        "household_supplies.laundry" to Triple("Laundry", "Стирка", "Прање веша"),
        "cafes_restaurants" to Triple("Cafes & restaurants", "Кафе и рестораны", "Кафићи и ресторани"),
        "cafes_restaurants.coffee" to Triple("Coffee", "Кофе", "Кафа"),
        "cafes_restaurants.restaurants" to Triple("Restaurants", "Рестораны", "Ресторани"),
        "cafes_restaurants.fast_food" to Triple("Fast food", "Фастфуд", "Брза храна"),
        "cafes_restaurants.food_delivery" to Triple("Food delivery", "Доставка еды", "Достава хране"),
        "cafes_restaurants.drinks" to Triple("Drinks", "Напитки", "Пића"),
        "transport" to Triple("Transport", "Транспорт", "Превоз"),
        "transport.public_transport" to Triple("Public transport", "Общественный транспорт", "Јавни превоз"),
        "transport.taxi" to Triple("Taxi", "Такси", "Такси"),
        "transport.fuel" to Triple("Fuel", "Топливо", "Гориво"),
        "transport.parking" to Triple("Parking", "Парковка", "Паркинг"),
        "transport.car_service" to Triple("Car service", "Автосервис", "Сервис аутомобила"),
        "transport.car_rental" to Triple("Car rental", "Аренда авто", "Изнајмљивање аутомобила"),
        "pharmacy" to Triple("Pharmacy", "Аптека", "Апотека"),
        "home" to Triple("Home", "Дом", "Дом"),
        "home.furniture" to Triple("Furniture", "Мебель", "Намештај"),
        "home.repairs" to Triple("Repairs", "Ремонт", "Поправке"),
        "home.plants" to Triple("Plants", "Растения", "Биљке"),
        "clothing" to Triple("Clothing", "Одежда", "Одећа"),
        "entertainment" to Triple("Entertainment", "Развлечения", "Забава"),
        "entertainment.cinema" to Triple("Cinema", "Кино", "Биоскоп"),
        "entertainment.concerts_events" to Triple("Concerts & events", "Концерты и события", "Концерти и догађаји"),
        "entertainment.games" to Triple("Games", "Игры", "Игре"),
        "entertainment.bars_nightlife" to Triple("Bars & nightlife", "Бары и ночная жизнь", "Барови и ноћни живот"),
        "subscriptions" to Triple("Subscriptions", "Подписки", "Претплате"),
        "training" to Triple("Training", "Тренировки", "Тренинг"),
        "training.sports_nutrition" to Triple("Sports nutrition", "Спортпит", "Спортска исхрана"),
        "rent" to Triple("Rent", "Аренда", "Кирија"),
        "utilities" to Triple("Utilities", "Коммунальные", "Комуналије"),
        "utilities.electricity" to Triple("Electricity", "Электричество", "Струја"),
        "utilities.water" to Triple("Water", "Вода", "Вода"),
        "utilities.heating" to Triple("Heating", "Отопление", "Грејање"),
        "phone_internet" to Triple("Phone & internet", "Связь и интернет", "Телефон и интернет"),
        "health" to Triple("Health", "Здоровье", "Здравље"),
        "health.doctor" to Triple("Doctor", "Врач", "Лекар"),
        "health.dentist" to Triple("Dentist", "Стоматолог", "Зубар"),
        "personal_care" to Triple("Personal care", "Уход за собой", "Лична нега"),
        "personal_care.cosmetics" to Triple("Cosmetics", "Косметика", "Козметика"),
        "personal_care.hairdresser" to Triple("Hairdresser", "Парикмахер", "Фризер"),
        "education" to Triple("Education", "Образование", "Образовање"),
        "travel" to Triple("Travel", "Путешествия", "Путовања"),
        "travel.accommodation" to Triple("Accommodation", "Жильё", "Смештај"),
        "gifts" to Triple("Gifts", "Подарки", "Поклони"),
        "pets" to Triple("Pets", "Питомцы", "Кућни љубимци"),
        "electronics" to Triple("Electronics", "Электроника", "Електроника"),
        "fees_taxes" to Triple("Fees & taxes", "Сборы и налоги", "Таксе и порези"),
        "sex" to Triple("Sex", "Секс", "Секс"),
        "other" to Triple("Other", "Другое", "Остало"),
    )

    fun langOf(locale: Locale): Lang = when (locale.language) {
        "ru" -> Lang.RU
        "sr" -> if (locale.script == "Latn") Lang.SR_LATN else Lang.SR
        else -> Lang.EN
    }

    fun name(key: String, lang: Lang): String? = names[key]?.let {
        when (lang) {
            Lang.EN -> it.first
            Lang.RU -> it.second
            Lang.SR -> it.third
            Lang.SR_LATN -> SerbianScript.toLatin(it.third)
        }
    }

    fun allNames(key: String): Set<String> = Lang.entries.mapNotNull { name(key, it) }.toSet()

    /** Renames starter categories that still carry a starter name into [lang]. */
    fun apply(db: SupportSQLiteDatabase, lang: Lang) {
        dev.anton.finance.data.db.Seed.ensureLaterStarters(db)
        val rows = mutableListOf<Triple<Long, String, String>>()
        db.query("SELECT id, stableKey, name FROM categories WHERE stableKey IS NOT NULL").use { c ->
            while (c.moveToNext()) rows += Triple(c.getLong(0), c.getString(1), c.getString(2))
        }
        rows.forEach { (id, key, current) ->
            val target = name(key, lang) ?: return@forEach
            if (current != target && current in allNames(key)) {
                db.execSQL("UPDATE categories SET name = ? WHERE id = ?", arrayOf<Any>(target, id))
            }
        }
    }
}
