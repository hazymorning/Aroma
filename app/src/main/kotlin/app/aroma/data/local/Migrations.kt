package app.aroma.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** The ways an older database becomes the current one. */
object Migrations {
    /**
     * From Aroma 1.1, whose database only kept copies of Mealie's answers, to the phone's own data. The
     * copies are kept aside under new names, for [app.aroma.data.sync.mealie.MealieLegacyImport] to
     * bring over at the next start, and the tables of the phone's data are made, empty.
     */
    val From1To2 =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("recipe_summary", "recipe_detail", "cache", "pending_change")) {
                    db.execSQL("ALTER TABLE `$table` RENAME TO `legacy_$table`")
                }
                Version2.forEach(db::execSQL)
            }
        }

    val All = arrayOf(From1To2)

    /** The tables and indexes of version 2, as Room makes them for a new database. */
    private val Version2 =
        listOf(
            "CREATE TABLE IF NOT EXISTS `recipe` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`photoId` TEXT, `servings` REAL NOT NULL, `yieldText` TEXT, `readyMinutes` INTEGER, `rating` REAL, " +
                "`favorite` INTEGER NOT NULL, `lastCooked` INTEGER, `sourceUrl` TEXT, `createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, `userUpdatedAt` INTEGER NOT NULL, `prep_minutes` INTEGER, `prep_text` TEXT, " +
                "`cook_minutes` INTEGER, `cook_text` TEXT, `total_minutes` INTEGER, `total_text` TEXT, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_recipe_createdAt` ON `recipe` (`createdAt`)",
            "CREATE INDEX IF NOT EXISTS `index_recipe_readyMinutes` ON `recipe` (`readyMinutes`)",
            "CREATE INDEX IF NOT EXISTS `index_recipe_lastCooked` ON `recipe` (`lastCooked`)",
            "CREATE TABLE IF NOT EXISTS `ingredient` (`recipeId` TEXT NOT NULL, `position` INTEGER NOT NULL, `id` TEXT NOT NULL, " +
                "`section` TEXT, `quantity` REAL NOT NULL, `note` TEXT NOT NULL, `linkedRecipe` TEXT, `unit_name` TEXT, " +
                "`unit_pluralName` TEXT, `unit_abbreviation` TEXT, `unit_pluralAbbreviation` TEXT, `unit_useAbbreviation` INTEGER, " +
                "`unit_useFraction` INTEGER, `unit_standardQuantity` REAL, `unit_standardUnit` TEXT, `food_name` TEXT, " +
                "`food_pluralName` TEXT, `food_aisle` TEXT, PRIMARY KEY(`recipeId`, `position`), " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE TABLE IF NOT EXISTS `step` (`recipeId` TEXT NOT NULL, `position` INTEGER NOT NULL, `id` TEXT NOT NULL, " +
                "`title` TEXT, `text` TEXT NOT NULL, `ingredientIds` TEXT NOT NULL, `durationSeconds` INTEGER, " +
                "PRIMARY KEY(`recipeId`, `position`), " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE TABLE IF NOT EXISTS `recipe_note` (`recipeId` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, `text` TEXT NOT NULL, PRIMARY KEY(`recipeId`, `position`), " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE TABLE IF NOT EXISTS `nutrition` (`recipeId` TEXT NOT NULL, `kind` TEXT NOT NULL, `value` TEXT NOT NULL, " +
                "PRIMARY KEY(`recipeId`, `kind`), " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE TABLE IF NOT EXISTS `organizer` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`key` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_organizer_type_key` ON `organizer` (`type`, `key`)",
            "CREATE TABLE IF NOT EXISTS `recipe_organizer` (`recipeId` TEXT NOT NULL, `organizerId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, PRIMARY KEY(`recipeId`, `organizerId`), " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`organizerId`) REFERENCES `organizer`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_recipe_organizer_organizerId` ON `recipe_organizer` (`organizerId`)",
            "CREATE TABLE IF NOT EXISTS `cookbook` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `rule` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `cookbook_recipe` (`cookbookId` TEXT NOT NULL, `recipeId` TEXT NOT NULL, " +
                "PRIMARY KEY(`cookbookId`, `recipeId`), " +
                "FOREIGN KEY(`cookbookId`) REFERENCES `cookbook`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_cookbook_recipe_recipeId` ON `cookbook_recipe` (`recipeId`)",
            "CREATE TABLE IF NOT EXISTS `cooked` (`id` TEXT NOT NULL, `recipeId` TEXT NOT NULL, `cookedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_cooked_recipeId` ON `cooked` (`recipeId`)",
            "CREATE TABLE IF NOT EXISTS `meal_plan` (`id` TEXT NOT NULL, `day` TEXT NOT NULL, `meal` TEXT NOT NULL, " +
                "`recipeId` TEXT, `title` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_meal_plan_day` ON `meal_plan` (`day`)",
            "CREATE INDEX IF NOT EXISTS `index_meal_plan_recipeId` ON `meal_plan` (`recipeId`)",
            "CREATE TABLE IF NOT EXISTS `shopping_list` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `aisle` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `key` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_aisle_key` ON `aisle` (`key`)",
            "CREATE TABLE IF NOT EXISTS `shopping_list_aisle` (`listId` TEXT NOT NULL, `aisleId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, PRIMARY KEY(`listId`, `aisleId`), " +
                "FOREIGN KEY(`listId`) REFERENCES `shopping_list`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`aisleId`) REFERENCES `aisle`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_shopping_list_aisle_aisleId` ON `shopping_list_aisle` (`aisleId`)",
            "CREATE TABLE IF NOT EXISTS `shopping_item` (`id` TEXT NOT NULL, `listId` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `checked` INTEGER NOT NULL, `quantity` REAL NOT NULL, `note` TEXT NOT NULL, " +
                "`aisleId` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `unit_name` TEXT, " +
                "`unit_pluralName` TEXT, `unit_abbreviation` TEXT, `unit_pluralAbbreviation` TEXT, `unit_useAbbreviation` INTEGER, " +
                "`unit_useFraction` INTEGER, `unit_standardQuantity` REAL, `unit_standardUnit` TEXT, `food_name` TEXT, " +
                "`food_pluralName` TEXT, `food_aisle` TEXT, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`listId`) REFERENCES `shopping_list`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`aisleId`) REFERENCES `aisle`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
            "CREATE INDEX IF NOT EXISTS `index_shopping_item_listId` ON `shopping_item` (`listId`)",
            "CREATE INDEX IF NOT EXISTS `index_shopping_item_aisleId` ON `shopping_item` (`aisleId`)",
            "CREATE TABLE IF NOT EXISTS `shopping_item_recipe` (`itemId` TEXT NOT NULL, `recipeId` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, PRIMARY KEY(`itemId`, `recipeId`), " +
                "FOREIGN KEY(`itemId`) REFERENCES `shopping_item`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE TABLE IF NOT EXISTS `aisle_memory` (`key` TEXT NOT NULL, `aisleId` TEXT NOT NULL, PRIMARY KEY(`key`), " +
                "FOREIGN KEY(`aisleId`) REFERENCES `aisle`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX IF NOT EXISTS `index_aisle_memory_aisleId` ON `aisle_memory` (`aisleId`)",
            "CREATE VIRTUAL TABLE IF NOT EXISTS `recipe_search` USING FTS4(`recipeId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`body` TEXT NOT NULL, `nameKey` TEXT NOT NULL, tokenize=unicode61 `remove_diacritics=1`, notindexed=`recipeId`, " +
                "notindexed=`nameKey`)",
            "CREATE TABLE IF NOT EXISTS `pantry_needs` (`recipeId` TEXT NOT NULL, `format` INTEGER NOT NULL, " +
                "`recipeVersion` INTEGER NOT NULL, `needs` TEXT NOT NULL, PRIMARY KEY(`recipeId`), " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipe`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE TABLE IF NOT EXISTS `mealie_recipe` (`localId` TEXT NOT NULL, `mealieId` TEXT NOT NULL, " +
                "`slug` TEXT NOT NULL, `serverVersion` TEXT, `localVersion` INTEGER NOT NULL, `base` TEXT NOT NULL, " +
                "`complete` INTEGER NOT NULL, `photoVersion` TEXT, `photoId` TEXT, `rating` REAL, `favorite` INTEGER NOT NULL, " +
                "PRIMARY KEY(`localId`))",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_mealie_recipe_mealieId` ON `mealie_recipe` (`mealieId`)",
            "CREATE INDEX IF NOT EXISTS `index_mealie_recipe_photoId` ON `mealie_recipe` (`photoId`)",
            "CREATE TABLE IF NOT EXISTS `mealie_link` (`kind` TEXT NOT NULL, `localId` TEXT NOT NULL, `mealieId` TEXT NOT NULL, " +
                "`localVersion` INTEGER NOT NULL, `base` TEXT, PRIMARY KEY(`kind`, `localId`))",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_mealie_link_kind_mealieId` ON `mealie_link` (`kind`, `mealieId`)",
            "CREATE TABLE IF NOT EXISTS `mealie_item` (`localId` TEXT NOT NULL, `listId` TEXT NOT NULL, " +
                "`mealieId` TEXT NOT NULL, `localVersion` INTEGER NOT NULL, `base` TEXT NOT NULL, PRIMARY KEY(`localId`))",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_mealie_item_mealieId` ON `mealie_item` (`mealieId`)",
            "CREATE INDEX IF NOT EXISTS `index_mealie_item_listId` ON `mealie_item` (`listId`)",
            "CREATE TABLE IF NOT EXISTS `mealie_queue` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `listId` TEXT NOT NULL, " +
                "`itemId` TEXT NOT NULL, `kind` TEXT NOT NULL, `payload` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `mealie_claim` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `newest` TEXT, `source` TEXT, " +
                "`name` TEXT, `askedAt` INTEGER NOT NULL, `heldUntil` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
}
