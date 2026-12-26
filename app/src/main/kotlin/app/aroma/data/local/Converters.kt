package app.aroma.data.local

import androidx.room.TypeConverter
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Meal
import app.aroma.core.model.enumOrNull
import kotlinx.serialization.json.Json
import java.time.LocalDate

class Converters {
    @TypeConverter
    fun day(text: String): LocalDate = LocalDate.parse(text)

    @TypeConverter
    fun text(day: LocalDate): String = day.toString()

    @TypeConverter
    fun meal(name: String): Meal = enumOrNull<Meal>(name) ?: Meal.Dinner

    @TypeConverter
    fun name(meal: Meal): String = meal.name

    /** A cookbook whose rule cannot be read keeps the recipes Mealie last listed in it. */
    @TypeConverter
    fun rule(json: String): CookbookRule = runCatching { RuleJson.decodeFromString<CookbookRule>(json) }.getOrDefault(CookbookRule.Own)

    @TypeConverter
    fun json(rule: CookbookRule): String = RuleJson.encodeToString(rule)

    private companion object {
        val RuleJson =
            Json {
                ignoreUnknownKeys = true
                classDiscriminator = "kind"
            }
    }
}
