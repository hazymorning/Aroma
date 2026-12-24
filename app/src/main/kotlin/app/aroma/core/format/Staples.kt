package app.aroma.core.format

import app.aroma.core.model.Staple

/**
 * Which [Staple]s a food counts as, in German and English whatever the app language.
 * German compounds count too ("Olivenöl"), unless a part makes them less common ("Sesamöl", "Puderzucker").
 */
internal object Staples {
    /** [line] is the whole line, for cues such as "bell" pepper, "dried" herbs or a teaspoon of them. */
    fun of(words: List<String>, line: String): Set<Staple> {
        val head = words.last()
        val said = FoodWords.of(line)
        return buildSet {
            Rules.forEach { if (it.matches(words, head)) add(it.staple) }
            if (pepper(words, head, said)) add(Staple.Pepper)
            if (spice(words, head, said)) add(Staple.Spices)
        }
    }

    private class Rule(
        val staple: Staple,
        german: String,
        english: String,
        except: String? = null,
        private val compounds: Boolean = true,
    ) {
        private val endings = words(german)
        private val keys = (endings + words(english)).map(Pantry::key).toSet()
        private val vetoes = except?.let(::words).orEmpty()

        fun matches(words: List<String>, head: String): Boolean {
            val named = Pantry.key(head) in keys || (compounds && endings.any { head.length > it.length + 1 && head.endsWith(it) })
            return named && words.none { it.hasAny(vetoes) }
        }
    }

    private val Rules =
        listOf(
            Rule(Staple.Salt, "salz", "salt", except = "pökel nitrit curing"),
            Rule(
                Staple.Oil,
                "öl",
                "oil",
                except =
                    """
                    sesam kokos coconut trüffel truffle kürbiskern pumpkin walnuss walnut haselnuss hazelnut chili erdnuss peanut leinöl
                    linseed flaxseed avocado macadamia argan mandel almond pistazie pistachio
                    """,
            ),
            Rule(Staple.Water, "wasser", "water", except = "rosen rose blüten blossom kokos coconut tonic"),
            Rule(
                Staple.Sugar,
                "zucker",
                "sugar",
                except = "puder vanill gelier hagel kandis powdered icing confectioner kokosblüten coconut palm",
            ),
            Rule(
                Staple.Flour,
                "mehl",
                "flour",
                except =
                    """
                    mandel almond kokos coconut kichererbsen chickpea reis rice mais corn buchweizen buckwheat hafer oat soja soy
                    lupinen tapioka tapioca kartoffel potato panier semmel ^weck mutschel johannisbrot guar
                    """,
            ),
            Rule(
                Staple.Butter,
                "butter",
                "butter",
                except = "erdnuss peanut kakao cocoa mandel almond cashew nuss nut apfel apple shea kräuter herb knoblauch garlic",
            ),
            // "Brei" is no egg.
            Rule(Staple.Eggs, "ei eigelb eiweiß eiklar eidotter", "egg yolk", compounds = false),
            Rule(
                Staple.Milk,
                "milch",
                "milk",
                except =
                    """
                    kokos coconut mandel almond hafer oat soja soy reis rice butter kondens condensed evaporated dosen cashew
                    """,
            ),
            Rule(Staple.Vinegar, "essig", "vinegar", except = "balsam reis rice sherry himbeer raspberry"),
            Rule(Staple.Stock, "brühe fond bouillon brühwürfel", "stock broth bouillon"),
            Rule(Staple.Mustard, "senf", "mustard", except = "saat körner korn samen seed pulver powder"),
            Rule(Staple.Honey, "honig", "honey"),
        )

    /** A part that starts with ^ counts only at the beginning of a word, so "^weck" is in "Weckmehl", but not in "Allzweckmehl". */
    private fun String.hasAny(parts: Set<String>): Boolean = parts.any { it in "^$this" }

    /** Pepper the spice; a lone English "pepper" counts unless the line hints at the vegetable ("red", "bell"). */
    private fun pepper(words: List<String>, head: String, said: List<FoodWord>): Boolean =
        head.endsWith("pfeffer") ||
            head.startsWith("pfefferk") ||
            head in setOf("peppercorn", "peppercorns") ||
            (words == listOf("pepper") && said.none { it.key in Vegetable })

    private val Vegetable =
        words(
            """
            red green yellow orange bell sweet chili chilli jalapeno jalapeño roasted banana poblano habanero scotch serrano shishito
            """,
        )

    /**
     * Spices, powders not meant for baking, and herbs (or paprika) the line marks as dried or measures by pinch or teaspoon.
     * Any fresh cue, such as "Bund" or "gehackt", rules a herb out.
     */
    private fun spice(words: List<String>, head: String, said: List<FoodWord>): Boolean {
        val powder = head in setOf("powder", "seasoning", "spice") || head.endsWith("pulver") || head.endsWith("gewürz")
        val chiliFlakes = words.any { it == "flakes" || it.endsWith("flocken") } && words.any { it.startsWith("chil") || it == "pepper" }
        return when {
            words.any { it in Spices } || chiliFlakes -> true
            powder && words.none { it.hasAny(Baking) } -> true
            words.none { it in Herbs } || said.any { it.stem in FreshCues } -> false
            else -> said.any { it.stem in DriedCues }
        }
    }

    private val Spices =
        words(
            """
            kreuzkümmel kümmel kurkuma zimt zimtstange zimtstangen muskat muskatnuss nelken gewürznelken gewürznelke lorbeer
            lorbeerblatt lorbeerblätter piment kardamom sternanis anis fenchelsamen senfsaat senfkörner bockshornklee cayenne
            cayennepfeffer oregano majoran bohnenkraut garam masala zaatar sumach sumac provence gewürzmischung
            cumin caraway turmeric cinnamon nutmeg allspice cardamom anise fenugreek marjoram bay
            """,
        )

    /** Powders that are no spices: "Backpulver", "Kakaopulver", "baking powder". */
    private val Baking =
        words("back baking kakao cocoa pudding custard protein eiweiß ^eipulver vollei milch milk kaffee coffee espresso matcha gelatin")

    private val Herbs =
        words(
            """
            paprika chili chilli curry koriander coriander ingwer ginger thymian thyme rosmarin rosemary basilikum basil petersilie
            parsley dill minze mint salbei sage estragon tarragon kräuter herbs kerbel chervil liebstöckel
            """,
        )

    private val DriedCues =
        FoodWords.stems(
            """
            gemahlen getrocknet gerebelt edelsüß rosenscharf geräuchert dried ground smoked pulver powder flocken flakes
            tl teelöffel teel msp messerspitze prise tsp teaspoon pinch
            """,
        )

    private val FreshCues =
        FoodWords.stems(
            """
            frisch fresh gehackt chopped gerieben grated minced gepresst blätter blatt leaves leaf bund bunch zweig sprig stiel stängel
            handvoll handful topf
            """,
        )
}
