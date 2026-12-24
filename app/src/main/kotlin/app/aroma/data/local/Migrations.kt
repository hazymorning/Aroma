package app.aroma.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object Migrations {
    /** Aroma 1.1 only kept a copy of Mealie's data. It is taken over at the next start. */
    val From1To2 =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("recipe_summary", "recipe_detail", "cache", "pending_change")) {
                    db.execSQL("ALTER TABLE `$table` RENAME TO `legacy_$table`")
                }
                Version2.forEach(db::execSQL)
            }
        }

    val From2To3 =
        object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `mealie_sync_pass` (`slot` INTEGER NOT NULL, `id` TEXT NOT NULL, " +
                        "`connectionId` TEXT NOT NULL, `full` INTEGER NOT NULL, `localOnly` INTEGER NOT NULL, `phase` TEXT NOT NULL, " +
                        "`portion` INTEGER NOT NULL, `page` INTEGER NOT NULL, `position` TEXT, `boundary` TEXT, `listed` INTEGER NOT NULL, " +
                        "`processed` INTEGER NOT NULL, `saved` INTEGER NOT NULL, `estimated` INTEGER, `pause` TEXT, `retryAt` INTEGER, " +
                        "`pendingFull` INTEGER NOT NULL, `pendingLocal` INTEGER NOT NULL, `completedAt` INTEGER, " +
                        "`lastSuccessfulAt` INTEGER, `lastFullAt` INTEGER, `ratingsJson` TEXT, `createLocalId` TEXT, " +
                        "`createName` TEXT, `createSince` INTEGER, `deferred` INTEGER NOT NULL, PRIMARY KEY(`slot`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `mealie_catalog` (`passId` TEXT NOT NULL, `id` TEXT NOT NULL, " +
                        "`summary` TEXT NOT NULL, `missing` INTEGER NOT NULL, PRIMARY KEY(`passId`, `id`))",
                )
            }
        }

    val From3To4 =
        object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (counter in listOf("added", "updated", "unchanged")) {
                    db.execSQL("ALTER TABLE `mealie_sync_pass` ADD COLUMN `$counter` INTEGER NOT NULL DEFAULT 0")
                }
            }
        }

    val From4To5 =
        object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE mealie_restored_recipe (scope TEXT NOT NULL, localId TEXT NOT NULL PRIMARY KEY, " +
                        "mealieId TEXT NOT NULL, slug TEXT NOT NULL, serverVersion TEXT, localVersion INTEGER NOT NULL, " +
                        "base TEXT NOT NULL, complete INTEGER NOT NULL, photoVersion TEXT, photoId TEXT, " +
                        "rating REAL, favorite INTEGER NOT NULL)",
                )
            }
        }

    val From5To6 =
        object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE mealie_restored_local (localId TEXT NOT NULL PRIMARY KEY, version INTEGER NOT NULL, " +
                        "FOREIGN KEY(localId) REFERENCES recipe(id) ON DELETE CASCADE)",
                )
                // An interrupted first reconciliation can contain speculative matches from the old URL matcher.
                val interrupted = "phase = 'Outgoing' AND pause = 'Forbidden' AND completedAt IS NULL " +
                    "AND lastSuccessfulAt IS NULL AND createLocalId IS NULL AND full = 1"
                db.execSQL(
                    "INSERT INTO mealie_restored_local SELECT r.id, r.updatedAt FROM recipe r " +
                        "LEFT JOIN mealie_recipe l ON r.id = l.localId WHERE (l.localId IS NULL OR l.localVersion = -1) " +
                        "AND EXISTS (SELECT 1 FROM mealie_sync_pass WHERE $interrupted)",
                )
                db.execSQL(
                    "UPDATE mealie_sync_pass SET phase = 'Catalog', page = 1, position = NULL, boundary = NULL, " +
                        "listed = 0, processed = 0, saved = 0, added = 0, updated = 0, unchanged = 0, deferred = 0, " +
                        "estimated = NULL, ratingsJson = NULL, portion = portion + 1 WHERE $interrupted",
                )
                db.execSQL("DELETE FROM mealie_catalog WHERE EXISTS (SELECT 1 FROM mealie_restored_local)")
            }
        }

    // Older versions filled these defaults when reading a unit. Room now constructs IngredientUnit directly.
    val From6To7 =
        object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("ingredient", "shopping_item")) {
                    db.execSQL(
                        "UPDATE `$table` SET unit_abbreviation = COALESCE(unit_abbreviation, ''), " +
                            "unit_useAbbreviation = COALESCE(unit_useAbbreviation, 0), unit_useFraction = COALESCE(unit_useFraction, 1) " +
                            "WHERE unit_name IS NOT NULL AND (unit_abbreviation IS NULL OR unit_useAbbreviation IS NULL OR unit_useFraction IS NULL)",
                    )
                }
            }
        }

    val All = arrayOf(From1To2, From2To3, From3To4, From4To5, From5To6, From6To7)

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
