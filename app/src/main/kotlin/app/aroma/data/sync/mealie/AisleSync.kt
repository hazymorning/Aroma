package app.aroma.data.sync.mealie

import app.aroma.data.local.AisleEntity
import app.aroma.data.local.MealieKind
import app.aroma.data.local.MealieLink
import app.aroma.data.local.nameKey
import kotlinx.serialization.json.JsonObject

/** Syncs the aisles, which are Mealie's labels. A new name from the phone counts more than one from Mealie. */
internal class AisleSync(private val round: SyncRound) {
    private val api = round.api
    private val links = round.links
    private val dao = round.database.shopping()

    private val labelNames = mutableMapOf<String, String>()

    suspend fun run(): List<MealieLink> {
        val labels = api.labels().items.filter { it.name.isNotEmpty() }
        labels.associateTo(labelNames) { it.id to it.name }
        round.pass(
            MealieKind.Aisle,
            labels,
            rows = dao::aisles,
            row = dao::aisle,
            id = AisleEntity::id,
            adopt = ::adopt,
            merge = ::merge,
            create = ::create,
            removeOnPhone = { link, here ->
                if (here.updatedAt == link.localVersion || here.name == link.agreedName) dao.deleteAisle(here.id)
            },
            deleteInMealie = api::deleteLabel,
            changedAt = AisleEntity::updatedAt,
        )
        return links.links(MealieKind.Aisle)
    }

    /** Joins a new one of Mealie's with the phone's own of that name, or adds it to every list. */
    private suspend fun adopt(label: JsonObject) =
        round.transaction {
            val same = namesake(label.name)
            // Mealie may have "Obst" and "obst". The phone has one aisle for both, which goes with the first.
            if (same != null && links.link(MealieKind.Aisle, same.id) != null) return@transaction
            takeName(same ?: dao.addAisle(label.name, round.now()), label)
        }

    private suspend fun merge(link: MealieLink, here: AisleEntity, label: JsonObject) {
        val renamedHere = here.updatedAt != link.localVersion && here.name != label.name && here.name != link.agreedName
        val sent = renamedHere && round.item { agree(here, api.updateLabel(label.id, label.withName(here.name))) }
        if (!sent) takeName(here, label)
    }

    /** Gives the aisle the name it has in Mealie. Another one the phone calls so joins it. */
    private suspend fun takeName(here: AisleEntity, label: JsonObject) =
        round.transaction {
            var named = here
            if (here.name != label.name) {
                val now = round.now()
                namesake(label.name, except = here)?.let { other ->
                    dao.moveAisle(from = other.id, into = here.id, at = now)
                    dao.deleteAisle(other.id)
                    links.deleteLink(MealieKind.Aisle, other.id)
                }
                named = here.copy(name = label.name, key = nameKey(label.name), updatedAt = now)
                dao.upsertAisles(listOf(named))
            }
            agree(named, label)
        }

    /** The phone's aisle called [name]. One that goes by another name in Mealie by now gives the name up and gets the new one. */
    private suspend fun namesake(name: String, except: AisleEntity? = null): AisleEntity? {
        val same = dao.aisleByKey(nameKey(name))?.takeIf { it.id != except?.id } ?: return null
        val link = links.link(MealieKind.Aisle, same.id) ?: return same
        if (nameKey(labelNames[link.mealieId].orEmpty()) == nameKey(name)) return same
        dao.upsertAisles(listOf(same.copy(key = same.id)))
        return null
    }

    /** Without the right to add labels in Mealie, the phone's own aisles stay on the phone. */
    private suspend fun create(here: AisleEntity) {
        agree(here, round.organize { api.createLabel(NameDto(here.name)) } ?: return)
    }

    private suspend fun agree(here: AisleEntity, label: JsonObject) {
        labelNames[label.id] = label.name
        round.agree(MealieKind.Aisle, here.id, label, here.updatedAt)
    }

    private val MealieLink.agreedName: String? get() = base?.json()?.name
}
