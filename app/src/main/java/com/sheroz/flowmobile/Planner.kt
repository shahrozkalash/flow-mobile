package com.sheroz.flowmobile

/**
 * Offline, deterministic, slot-driven human-feeling script engine (v0.4.0).
 * Clean-room. No network, no AI model, no third-party code.
 *
 * Deep-audit fix: the topic is parsed into slots (protagonist, goal,
 * obstacle, place, prop, time, kind) and those slots drive the bible
 * AND every shot's action, dialogue and prompts — no more 7 fixed
 * stories with the topic discarded. Ten kinds (incl. horror, romance,
 * sports), beat + dialogue variants per shot position, seeded picks,
 * seedOffset ("Another version") reshuffles deterministically. The
 * bible is derived from the same slots the beats use, so place/time/
 * prop cannot contradict the shots. Banned machine-sounding phrases
 * ([BANNED_PHRASES]) never appear. Python mirror: tools/planner.py
 * (tables generated from one source; drift-guarded by tests).
 */
data class DialogueLine(val speaker: String, val line: String, val delivery: String)

data class ShotPlan(
    val index: Int,
    val beat: String,
    val title: String,
    var imagePrompt: String,
    var videoPrompt: String,
    var status: String = STATUS_PLANNED,
    var script: String = "",
    var dialogue: List<DialogueLine> = emptyList(),
    var continuityIn: String = "",
    var continuityOut: String = "",
    val credits: Int = CREDITS_PER_CLIP,
    val seconds: Int = SECONDS_PER_CLIP
) {
    companion object {
        const val STATUS_PLANNED = "planned"
        const val STATUS_COPIED = "copied"
        const val STATUS_GENERATED = "generated"
        const val STATUS_DOWNLOADED = "downloaded"
        const val STATUS_FAILED = "failed"
        val STATUSES = listOf(STATUS_PLANNED, STATUS_COPIED, STATUS_GENERATED, STATUS_DOWNLOADED, STATUS_FAILED)
        const val CREDITS_PER_CLIP = 10
        const val SECONDS_PER_CLIP = 8
    }
}

data class ProjectPlan(
    val topic: String,
    val characterLock: String,
    val styleLock: String,
    val aspect: String,
    val genre: String,
    val story: String,
    val shots: List<ShotPlan>,
    val title: String = "",
    val logline: String = "",
    val bible: String = "",
    val script: String = story,
    val kind: String = "drama",
    val seedOffset: Int = 0,
    val characterCard: String = "",
    val supportingCard: String = "",
    val placeCard: String = "",
    val visualReminder: String = ""
) {
    val totalCredits: Int get() = shots.sumOf { it.credits }
    val totalSeconds: Int get() = shots.sumOf { it.seconds }
}

object Planner {
    const val DAILY_FREE_CREDITS = 50
    const val SHOT_COUNT = 5
    const val DEFAULT_CHARACTER = ""
    const val DEFAULT_STYLE = "cinematic, warm natural light, realistic"
    const val VIDEO_PROMPT_CAP = 260
    const val IMAGE_PROMPT_CAP = 240
    const val NEGATIVE = "Avoid: different person, changed face, changed hairstyle, changed outfit, unlisted extra people, extra fingers, distorted hands, text, watermark, logo."

    val BANNED_PHRASES = listOf(
        "delve",
        "tapestry",
        "vibrant",
        "journey",
        "unleash",
        "elevate",
        "realm",
        "in a world where",
        "little did he know",
        "little did she know",
        "heart pounding",
        "eyes widened",
        "a sense of",
        "testament to",
        "embark",
        "whispers of",
        "golden hues",
        "breathtaking",
        "mesmerizing",
        "captivating",
        "furthermore",
        "moreover",
        "ultimately",
        "in conclusion",
        "nestled",
        "bustling",
        "enchanting",
        "magical",
        "whimsical",
        "radiant",
        "serene",
        "tranquil",
        "picturesque",
        "awe-inspiring",
        "unforgettable",
        "everlasting",
        "boundless",
        "limitless",
        "dreams come true",
        "follow your dreams",
        "never give up",
        "believe in yourself",
        "against all odds",
        "once upon a time",
        "happily ever after",
        "the air was filled",
        "filled with wonder",
        "sparkled with",
        "danced in the light",
        "a symphony of",
        "kaleidoscope"
    )
    private val URDU_MAP = mapOf("larka" to "boy", "larki" to "girl", "bacha" to "child", "bachi" to "girl", "pahar" to "mountain", "paharon" to "mountain", "pahari" to "mountain", "chadhna" to "climb", "charhna" to "climb", "urhna" to "fly", "urna" to "fly", "udna" to "fly", "billi" to "cat", "bandar" to "monkey", "gaon" to "village", "mohabbat" to "love", "pyar" to "love", "bhoot" to "ghost", "kutta" to "dog", "bakri" to "goat", "sheher" to "city", "chor" to "steal", "raat" to "night", "darya" to "river", "samandar" to "sea", "jangal" to "forest", "khet" to "field", "barish" to "rain", "machli" to "fish", "chahta" to "wants", "chahti" to "wants", "khelna" to "play", "jeetna" to "win", "bhagna" to "run", "tairna" to "swim", "khana" to "cook", "pakana" to "cook", "ghar" to "house", "dost" to "friend", "amma" to "mother", "abu" to "father", "subah" to "morning", "shaam" to "evening")
    private val KIND_SIGNALS: List<Pair<String, List<Pair<String, Int>>>> = listOf(
        "horror" to listOf("haunted" to 3, "ghost" to 3, "haveli" to 3, "horror" to 3, "scary" to 2, "bhoot" to 3, "dark" to 1, "night" to 1, "upstairs" to 1, "whisper" to 1),
        "romance" to listOf("love" to 3, "wedding" to 3, "romance" to 3, "strangers" to 2, "stranger" to 1, "heart" to 1, "marry" to 2, "date" to 1),
        "sports" to listOf("cricket" to 3, "football" to 3, "batsman" to 3, "race" to 3, "match" to 2, "trophy" to 2, "goal" to 1, "final" to 1, "win" to 1, "player" to 2, "runner" to 2, "stadium" to 2, "over" to 1),
        "scifi" to listOf("robot" to 3, "alien" to 3, "space" to 3, "planet" to 2, "machine" to 2, "future" to 1, "rocket" to 2),
        "animal" to listOf("monkey" to 3, "cat" to 3, "dog" to 3, "goat" to 3, "dolphin" to 3, "elephant" to 3, "fox" to 3, "rabbit" to 3, "donkey" to 3, "horse" to 3, "lion" to 3, "tiger" to 3, "bear" to 3, "deer" to 3, "bird" to 2, "fish" to 2, "animal" to 2),
        "child" to listOf("boy" to 2, "girl" to 2, "child" to 2, "kid" to 2, "school" to 2, "kite" to 2, "fly" to 1, "climb" to 1),
        "comedy" to listOf("funny" to 3, "comedy" to 3, "chair" to 1, "fix" to 1, "tape" to 1, "clown" to 2),
        "city" to listOf("bus" to 2, "driver" to 2, "office" to 2, "traffic" to 2, "station" to 2, "city" to 2, "late" to 1, "train" to 1),
        "nature" to listOf("river" to 2, "forest" to 2, "sea" to 2, "farm" to 2, "fisherman" to 2, "storm" to 1, "mountain" to 1, "village" to 1, "field" to 1, "rain" to 1, "swim" to 2, "lake" to 2)
    )
    private val GENRE_SIGNALS: List<Pair<String, List<Pair<String, Int>>>> = listOf(
        "sci-fi" to listOf("robot" to 3, "space" to 3, "alien" to 3, "planet" to 2),
        "horror" to listOf("haunted" to 3, "ghost" to 3, "haveli" to 3, "horror" to 3, "scary" to 2, "dark" to 1),
        "sports" to listOf("cricket" to 3, "football" to 3, "race" to 3, "match" to 2, "batsman" to 3),
        "romance" to listOf("love" to 3, "wedding" to 3, "strangers" to 2, "romance" to 3),
        "comedy" to listOf("funny" to 3, "comedy" to 3, "monkey" to 2, "cat" to 1, "goat" to 1),
        "adventure" to listOf("mountain" to 2, "river" to 2, "village" to 1, "travel" to 2, "climb" to 1, "fly" to 1, "sea" to 1)
    )
    // --- detailed character cards (v0.6.3; mirror tools/planner.py) ---
    data class CharacterCard(val card: String, val reminder: String,
        val hair: String, val top: String, val age: Int?,
        val gender: String, val name: String)
    private val CARD_ACCESSORIES_FEMALE = listOf("thin silver bangle, right wrist", "small gold stud earrings", "black hair tie, left wrist", "silver ring, right hand")
    private val CARD_ACCESSORIES_MALE = listOf("black digital watch, left wrist", "brown leather bracelet, right wrist", "silver ring, left hand", "dark-blue cap in one hand")
    private val CARD_BROWS = listOf("straight black", "softly arched black", "thick dark-brown", "neat dark-brown")
    private val CARD_COLOURS = listOf("mustard-yellow", "maroon", "teal", "rust-orange", "deep-green", "navy-blue", "cream", "charcoal-grey", "brick-red", "sky-blue", "olive-green", "plum-purple", "white", "black", "brown", "grey", "red", "blue", "green", "yellow", "orange", "pink")
    private val CARD_EYES = listOf("dark-brown almond", "black round", "hazel almond", "dark-brown deep-set", "black almond")
    private val CARD_FACE = listOf("oval", "round", "long oval", "soft square", "heart-shaped")
    private val CARD_FACIAL_HAIR = listOf("clean-shaven", "short black beard and moustache", "light black stubble", "neat moustache, clean-shaven cheeks")
    private val CARD_GESTURES = listOf("tugs one sleeve when thinking", "taps two fingers on thumb when deciding", "pushes hair back when nervous", "folds then unfolds arms before answering", "looks down, smiles before honest answers")
    private val CARD_HAIR_FEMALE = listOf("waist-length black braid, centre parting", "shoulder-length wavy dark-brown hair, side parting", "long black high ponytail, centre parting", "chest-length straight black hair behind both ears", "long dark-brown twin braids, centre parting")
    private val CARD_HAIR_MALE = listOf("short black hair, left parting", "cropped black hair, short fringe", "thick wavy black hair swept back", "short dark-brown hair, right parting", "close-cropped black hair, neat hairline")
    private val CARD_HAIR_OLD_FEMALE = listOf("silver-grey low bun, centre parting", "white-streaked black long braid", "grey hair in a neat bun")
    private val CARD_HAIR_OLD_MALE = listOf("short silver-grey hair, left parting", "thin grey hair combed back", "cropped white hair, neat hairline")
    private val CARD_LIPS = listOf("natural full", "medium natural", "full", "thin natural")
    private val CARD_MARKS = listOf("small mole below left eye", "faint scar through right eyebrow", "light freckles across nose and cheeks", "small mole, right cheek", "tiny birthmark, left chin")
    private val CARD_NOSE = listOf("small straight", "straight medium", "broad rounded", "narrow straight")
    private val CARD_OUTFITS_CHILD_FEMALE = listOf(Triple("mustard-yellow dotted kameez, maroon dupatta", "dark-blue shalwar", "scuffed white canvas shoes"), Triple("pink polka-dot frock, puff sleeves", "white leggings", "red canvas shoes"), Triple("sky-blue school shirt, navy collar", "navy-blue school trousers", "black school shoes"), Triple("deep-green kurta, yellow sleeve trim", "cream shalwar", "brown sandals"))
    private val CARD_OUTFITS_CHILD_MALE = listOf(Triple("red zip jacket, white T-shirt", "dark-blue jeans", "scuffed black canvas shoes"), Triple("sky-blue school shirt, navy collar", "navy-blue school trousers", "black school shoes"), Triple("olive-green sweater, brown elbow patches", "charcoal-grey trousers", "brown lace-up shoes"), Triple("mustard-yellow T-shirt, black chest stripe", "dark-blue shorts", "white canvas shoes"))
    private val CARD_OUTFITS_FEMALE = listOf(Triple("mustard-yellow dotted kameez, maroon dupatta", "dark-blue shalwar", "scuffed white canvas shoes"), Triple("teal knee-length kurta, white neckline embroidery", "cream straight trousers", "brown flat sandals"), Triple("rust-orange long shirt, black buttons, rolled sleeves", "black wide-leg trousers", "black flat shoes"), Triple("deep-green shalwar kameez, cream dupatta on right shoulder", "cream shalwar", "worn brown sandals"), Triple("navy-blue floral dress, three-quarter sleeves", "dark-blue leggings", "white canvas shoes"))
    private val CARD_OUTFITS_MALE = listOf(Triple("brick-red checked shirt, sleeves rolled up", "charcoal-grey trousers", "scuffed brown lace-up shoes"), Triple("sky-blue shirt, top button open", "navy-blue trousers", "black canvas shoes"), Triple("olive-green kurta, wooden buttons", "cream shalwar", "brown leather sandals"), Triple("cream shirt, thin blue stripes", "dark-blue jeans", "white trainers with grey laces"), Triple("charcoal-grey zip jacket, white T-shirt", "black trousers", "black running shoes"))
    private val CARD_OUTFITS_OLD_FEMALE = listOf(Triple("cream kameez, deep-green dupatta", "cream shalwar", "soft brown sandals"), Triple("plum-purple kurta, silver cuff trim", "dark-grey shalwar", "black flat shoes"), Triple("pale-blue shalwar kameez, white dupatta", "white shalwar", "worn brown sandals"))
    private val CARD_OUTFITS_OLD_MALE = listOf(Triple("cream kurta, brown waistcoat", "white shalwar", "brown leather sandals"), Triple("charcoal-grey sweater, checked shirt", "dark-brown trousers", "scuffed black shoes"), Triple("pale-blue shalwar kameez, navy waistcoat", "pale-blue shalwar", "brown sandals"))
    private val CARD_OUTFITS_SPORTS = listOf(Triple("deep-green cricket shirt, yellow trim, number 7", "white cricket trousers", "white cricket shoes with green laces"), Triple("brick-red running vest, white stripe", "black running shorts", "white running shoes with red laces"), Triple("navy-blue team shirt, sky-blue sleeves", "white sports trousers", "white trainers with blue laces"))
    private val CARD_SKIN = listOf("warm medium-brown", "golden-brown", "deep brown", "light olive-brown", "rich brown")
    private val CARD_SUPPORT_NAMES_CHILD_FEMALE = listOf("Areeba", "Maham", "Noor", "Hira")
    private val CARD_SUPPORT_NAMES_CHILD_MALE = listOf("Ali", "Ahmed", "Hamza", "Usman")
    private val CARD_SUPPORT_NAMES_FEMALE = listOf("Rasheeda", "Shamim", "Razia", "Naseem", "Shazia", "Rubina", "Samina", "Farzana")
    private val CARD_SUPPORT_NAMES_MALE = listOf("Karim", "Ramzan", "Sadiq", "Rafiq", "Naseer", "Aslam", "Bashir", "Hanif")
    private val CARD_VOICES_CHILD = listOf("clear young voice, quick Urdu accent, short bursts", "bright young voice, breathless, Punjabi Urdu accent", "soft young voice, faster when excited")
    private val CARD_VOICES_FEMALE = listOf("clear medium voice, calm Urdu accent, unhurried", "warm low voice, Punjabi Urdu accent, slow", "bright clear voice, Karachi Urdu accent, quick")
    private val CARD_VOICES_MALE = listOf("steady medium-deep voice, Punjabi Urdu accent", "clear medium voice, Karachi Urdu accent, quick", "warm deep voice, slow Urdu accent")
    private val CARD_ANIMAL_SIZES = mapOf("monkey" to "55 cm tall sitting, lean long arms", "cat" to "about 45 cm long, slim body with a long balancing tail", "dog" to "about 55 cm tall at the shoulder, sturdy body", "goat" to "about 70 cm tall at the shoulder, narrow body and thin legs", "dolphin" to "about 2 metres long, smooth torpedo-shaped body", "elephant" to "about 2.6 metres tall at the shoulder, massive rounded body", "fox" to "about 45 cm tall at the shoulder, slim body and bushy tail", "rabbit" to "about 35 cm long, compact rounded body", "donkey" to "about 1.1 metres tall at the shoulder, sturdy narrow body", "horse" to "about 1.6 metres tall at the shoulder, muscular body", "lion" to "about 1.1 metres tall at the shoulder, powerful body", "tiger" to "about 1 metre tall at the shoulder, muscular striped body", "bear" to "about 1.2 metres tall on all fours, heavy rounded body", "deer" to "about 1 metre tall at the shoulder, slender body and thin legs", "bird" to "about 25 cm long, light rounded body", "fish" to "about 30 cm long, streamlined body")
    private val CARD_ANIMAL_FURS = mapOf("monkey" to "grey-brown fur, cream chest and belly", "cat" to "orange tabby fur with darker stripes on the back and tail", "dog" to "short sandy-brown fur with a white chest patch", "goat" to "rough white and light-brown patched fur", "dolphin" to "smooth blue-grey skin, paler underneath", "elephant" to "wrinkled grey skin with sparse dark hairs", "fox" to "rust-orange fur, cream chest, black lower legs", "rabbit" to "soft grey-brown fur with a white underside", "donkey" to "short grey-brown fur with a pale muzzle and belly", "horse" to "glossy chestnut-brown coat with a black mane and tail", "lion" to "short tawny-gold fur with a darker brown mane", "tiger" to "orange fur with bold black stripes and a white belly", "bear" to "thick dark-brown fur", "deer" to "reddish-brown fur with pale spots along the sides", "bird" to "blue-grey feathers with a rust-red breast", "fish" to "silver-blue scales with a darker blue back")
    private val CARD_ANIMAL_EARS = mapOf("monkey" to "round sideways ears, left edge torn", "cat" to "pointed ears with pale pink inner ears", "dog" to "floppy dark-brown ears", "goat" to "long drooping ears and short curved horns", "dolphin" to "small ear openings behind the eyes, curved dorsal fin", "elephant" to "very large fan-shaped ears", "fox" to "tall pointed ears with black backs", "rabbit" to "long upright ears with pale inner ears", "donkey" to "very long upright ears with pale inner ears", "horse" to "short pointed ears that swivel toward sounds", "lion" to "round ears half-hidden in the mane", "tiger" to "round ears with white spots on the backs", "bear" to "small round ears", "deer" to "large oval ears that turn toward sounds", "bird" to "small ear openings hidden under smooth head feathers", "fish" to "small gill covers behind the head")
    private val CARD_ANIMAL_TAILS = mapOf("monkey" to "long curling tail, darker tip", "cat" to "long striped tail with a white tip", "dog" to "medium tail carried high, white tip", "goat" to "short upright tail", "dolphin" to "broad horizontal tail fluke with a centre notch", "elephant" to "thin tail with a tuft of dark hair at the end", "fox" to "very bushy tail with a white tip", "rabbit" to "short round white tail", "donkey" to "thin tail with a dark tuft at the end", "horse" to "long black tail reaching the hocks", "lion" to "long tail with a dark tuft at the end", "tiger" to "long striped tail with a dark tip", "bear" to "very short tail", "deer" to "short tail, white underneath", "bird" to "short forked tail", "fish" to "forked tail fin with translucent edges")
    private val CARD_ANIMAL_PAWS = mapOf("dolphin" to "two smooth pectoral flippers", "fish" to "translucent side fins", "bird" to "thin grey legs and three-toed feet", "elephant" to "thick column legs and wide flat feet", "goat" to "thin legs and dark split hooves", "deer" to "thin legs and dark split hooves", "horse" to "long legs and dark hooves", "donkey" to "thin legs and dark hooves")
    private val CARD_ANIMAL_VOICES = mapOf("monkey" to "sharp chattering calls, rising when excited", "cat" to "short clear meows", "dog" to "short friendly barks", "goat" to "bleating calls with a wobble at the end", "dolphin" to "clicking and whistling sounds", "bird" to "short repeated chirps")
    private val CARD_ROBOT_BODIES = listOf("rounded white plastic body with a teal chest panel", "boxy cream metal body, rust-orange panels", "small round silver-grey body with a navy-blue chest panel")
    private val CARD_ROBOT_HEADS = listOf("round head with a dark glass face panel", "dome head, smooth black visor", "small square head with rounded corners and a dark screen face")
    private val CARD_ROBOT_EYES = listOf("two round cyan glowing eyes", "two oval amber glowing eyes", "two round green glowing eyes")
    private val CARD_ROBOT_LIMBS = listOf("short jointed arms with three-finger hands and two stubby legs with flat feet", "thin jointed arms with round gripper hands and small wheels instead of feet", "short mitten hands, wide rubber feet")
    private val CARD_ROBOT_LIGHTS = listOf("small red battery light on the chest", "round blue status light in the centre of the chest", "thin green chest light strip")
    private val CARD_ROBOT_DAMAGE = listOf("left scratches, dented lower corner", "scuffed paint on both hands and a cracked sticker on the chest", "dust in the joints and one loose panel screw")
    private val CARD_ROBOT_VOICES = listOf("soft electronic voice, medium pitch, polite and slightly hesitant", "clear synthetic voice with a gentle Urdu accent and careful pace", "small beeping electronic voice, cheerful but never loud")
    private fun cardColoursIn(text: String): List<String> =
        CARD_COLOURS.filter { it in text.lowercase() }

    private fun pickDistinctText(rng: Rng, items: List<String>,
                                 avoidText: String): String {
        val avoid = cardColoursIn(avoidText)
        var picked = rng.pick(items); var tries = 0
        while (avoid.isNotEmpty() && avoid.any { it in picked.lowercase() } &&
               tries < items.size) {
            picked = rng.pick(items); tries++
        }
        return picked
    }

    private fun pickDistinctOutfit(rng: Rng,
            items: List<Triple<String, String, String>>,
            avoidText: String): Triple<String, String, String> {
        val avoid = cardColoursIn(avoidText)
        var picked = rng.pick(items); var tries = 0
        while (avoid.isNotEmpty() &&
               avoid.any { it in picked.toString().lowercase() } &&
               tries < items.size) {
            picked = rng.pick(items); tries++
        }
        return picked
    }

    private fun segmentDetected(key: String, custom: String): Boolean {
        val low = " " + custom.lowercase() + " "
        val words = when (key) {
            "identity" -> listOf("year-old", "years old", "boy", "girl",
                "woman", "man", "child", "kid", "old", "young",
                "grandmother", "grandfather", "mother", "father", "teen")
            "build" -> listOf(" cm", "feet tall", "tall build", "short build",
                "slim", "heavy build", "stocky", "lean build")
            "skin" -> listOf("skin", "complexion")
            "face" -> listOf("face", "oval", "round-faced", "square-jawed")
            "eyes" -> listOf("eye", "eyes")
            "brows" -> listOf("eyebrow", "eyebrows", "brow", "brows")
            "nose" -> listOf("nose")
            "lips" -> listOf("lip", "lips", "mouth")
            "hair" -> listOf("hair", "braid", "ponytail", "bun", "hijab",
                "bald", "fringe", "parting", "dupatta over her head")
            "facial_hair" -> listOf("beard", "moustache", "mustache",
                "stubble", "clean-shaven", "clean shaven")
            "top" -> listOf("jacket", "shirt", "kameez", "kurta", "dress",
                "uniform", "sweater", "coat", "hoodie", "blouse", "hijab",
                "frock", "vest", "t-shirt", "waistcoat")
            "bottom" -> listOf("trousers", "pants", "jeans", "shalwar",
                "skirt", "shorts", "leggings")
            "shoes" -> listOf("shoes", "boots", "sandals", "trainers",
                "sneakers", "footwear")
            "accessory" -> listOf("watch", "bangle", "bracelet", "scarf",
                "glasses", "earring", "earrings", "necklace", "cap", "hat",
                "hijab", "ring")
            "mark" -> listOf("mole", "scar", "freckles", "birthmark")
            "voice" -> listOf("voice", "accent")
            "gesture" -> listOf("gesture", "habit", "tugs", "taps two fingers")
            "species" -> listOf("monkey", "cat", "dog", "goat", "dolphin",
                "elephant", "fox", "rabbit", "donkey", "horse", "lion",
                "tiger", "bear", "deer", "bird", "fish")
            "size" -> listOf(" cm", "kg", "metres tall", "meters tall")
            "fur" -> listOf("fur", "coat", "feathers", "scales", "skin")
            "ears" -> listOf("ear", "ears")
            "tail" -> listOf("tail", "fin", "fluke")
            "marking" -> listOf("collar", "marking", "patch", "stripe", "spot")
            "paws" -> listOf("paw", "paws", "hoof", "hooves", "feet")
            "body" -> listOf("shell", "body", "metal", "plastic", "dented",
                "white", "round", "boxy")
            "head" -> listOf("head", "face panel", "visor")
            "limbs" -> listOf("arm", "arms", "leg", "legs", "wheel", "wheels")
            "lights" -> listOf("light", "lights", "led", "glowing")
            "damage" -> listOf("scratch", "scratches", "dent", "dented", "crack")
            else -> emptyList()
        }
        if (key == "identity" &&
            Regex("\\b\\d{1,3}\\s*(?:year|yr)").containsMatchIn(low)) return true
        return words.any { it in low }
    }

    private fun assembleCard(custom: String,
                             segments: List<Pair<String, String>>): String {
        val filled = segments.filter {
            !(custom.isNotBlank() && segmentDetected(it.first, custom))
        }.map { it.second }
        return if (custom.isNotBlank())
            custom.trimEnd(' ', '.') + "; " + filled.joinToString("; ") + "."
        else filled.joinToString("; ") + "."
    }

    private fun humanAgeGender(name: String, hero: String, kind: String,
            pronoun: String, topicLow: String):
            Triple<String, String, List<Int>> {
        val femaleNames = setOf("Zainab", "Sana", "Maryam", "Fatima",
            "Mahnoor", "Iqra", "Nadia", "Farah", "Meera", "Ayesha", "Rani",
            "Elena", "Marta", "Bibi")
        val female = pronoun == "she" || name in femaleNames || has(topicLow,
            listOf("woman", "girl", "mother", "sister", "grandmother",
                   "queen", "princess", "witch", "lady", "hijab"))
        val heroLow = hero.lowercase()
        return when {
            "grandmother" in heroLow || "old woman" in heroLow ->
                Triple("female", "grandmother", (68..82).toList())
            "grandfather" in heroLow || "old man" in heroLow ->
                Triple("male", "grandfather", (68..82).toList())
            kind == "child" || has(heroLow, listOf("boy", "girl", "child", "kid")) ->
                Triple(if (female) "female" else "male",
                       if (female) "girl" else "boy", (9..13).toList())
            kind == "romance" ->
                Triple(if (female) "female" else "male",
                       if (female) "woman" else "man", (24..34).toList())
            kind == "sports" ->
                Triple(if (female) "female" else "male",
                       if (female) "young woman" else "young man",
                       (17..27).toList())
            has(heroLow, listOf("mother", "father")) ->
                Triple(if (female) "female" else "male",
                       if (female) "mother" else "father", (34..49).toList())
            kind == "nature" && name.startsWith("Old ") ->
                Triple("male", "old man", (66..79).toList())
            else -> Triple(if (female) "female" else "male",
                           if (female) "woman" else "man", (24..45).toList())
        }
    }

    private fun humanCard(rng: Rng, name: String, hero: String,
            kind: String, pronoun: String, topicLow: String,
            custom: String = "", avoidText: String = "",
            ageGender: Triple<String, String, List<Int>>? = null,
            roleLabel: String? = null): CharacterCard {
        val (gender, label0, ages) = ageGender ?:
            humanAgeGender(name, hero, kind, pronoun, topicLow)
        val label = roleLabel ?: label0
        val age = rng.pick(ages)
        val child = age < 16; val old = age >= 60
        val heights: List<Int>; val builds: List<String>
        when {
            child -> { heights = (128..152).toList()
                       builds = listOf("slim", "small wiry", "slight") }
            old -> { heights = if (gender == "female") (150..167).toList()
                               else (160..175).toList()
                     builds = listOf("slight", "lean", "rounded") }
            gender == "female" -> { heights = (155..171).toList()
                builds = listOf("slim", "average", "rounded", "athletic") }
            else -> { heights = (166..184).toList()
                builds = listOf("lean", "average", "broad", "athletic") }
        }
        val height = rng.pick(heights); val build = rng.pick(builds)
        val hairPool: List<String>; var outfitPool:
            List<Triple<String, String, String>>
        when {
            old -> {
                hairPool = if (gender == "female") CARD_HAIR_OLD_FEMALE
                           else CARD_HAIR_OLD_MALE
                outfitPool = if (gender == "female") CARD_OUTFITS_OLD_FEMALE
                             else CARD_OUTFITS_OLD_MALE
            }
            child -> {
                hairPool = if (gender == "female") CARD_HAIR_FEMALE
                           else CARD_HAIR_MALE
                outfitPool = if (gender == "female") CARD_OUTFITS_CHILD_FEMALE
                             else CARD_OUTFITS_CHILD_MALE
            }
            else -> {
                hairPool = if (gender == "female") CARD_HAIR_FEMALE
                           else CARD_HAIR_MALE
                outfitPool = if (gender == "female") CARD_OUTFITS_FEMALE
                             else CARD_OUTFITS_MALE
            }
        }
        if (kind == "sports" && !child && !old) outfitPool = CARD_OUTFITS_SPORTS
        val hair = pickDistinctText(rng, hairPool, avoidText)
        val (top, bottom, shoes) = pickDistinctOutfit(rng, outfitPool, avoidText)
        val accessory = rng.pick(if (gender == "female")
            CARD_ACCESSORIES_FEMALE else CARD_ACCESSORIES_MALE)
        val voice = rng.pick(when {
            child -> CARD_VOICES_CHILD
            gender == "female" -> CARD_VOICES_FEMALE
            else -> CARD_VOICES_MALE
        })
        val segments = mutableListOf(
            "identity" to "$name, $age-year-old $label",
            "build" to "$height cm, $build build",
            "skin" to "${rng.pick(CARD_SKIN)} skin",
            "face" to "${rng.pick(CARD_FACE)} face",
            "eyes" to "${rng.pick(CARD_EYES)} eyes",
            "brows" to "${rng.pick(CARD_BROWS)} brows",
            "nose" to "${rng.pick(CARD_NOSE)} nose",
            "lips" to "${rng.pick(CARD_LIPS)} lips",
            "hair" to hair
        )
        if (gender == "male" && age >= 18)
            segments.add("facial_hair" to rng.pick(CARD_FACIAL_HAIR))
        segments += listOf(
            "top" to top, "bottom" to bottom, "shoes" to shoes,
            "accessory" to accessory, "mark" to rng.pick(CARD_MARKS),
            "voice" to voice, "gesture" to rng.pick(CARD_GESTURES)
        )
        return CharacterCard(assembleCard(custom, segments),
            "$name — $hair, $top, $shoes", hair, top, age, gender, name)
    }

    private fun animalCard(rng: Rng, name: String, hero: String,
                           custom: String = ""): CharacterCard {
        val species = hero.replace("the ", "").trim().ifBlank { "animal" }
        val size = CARD_ANIMAL_SIZES[species] ?: "small compact body"
        val fur = CARD_ANIMAL_FURS[species] ?:
            "short brown fur with a paler belly"
        val ear = CARD_ANIMAL_EARS[species] ?: "small rounded ears"
        val tail = CARD_ANIMAL_TAILS[species] ?: "medium tail with a darker tip"
        val marking = if (species in listOf("dolphin", "fish", "bird",
                "elephant", "lion", "tiger", "bear", "deer"))
            rng.pick(listOf("pale patch over the left eye",
                "small scar on the right side of the face",
                "darker patch on the left shoulder"))
        else rng.pick(listOf("thin red collar with a small brass bell",
            "blue woven collar with a round metal tag",
            "pale patch over the left eye",
            "dark patch on the right front leg"))
        val eyes = rng.pick(listOf("large dark-brown round eyes",
            "amber-brown round eyes", "dark glossy round eyes"))
        val paws = CARD_ANIMAL_PAWS[species] ?:
            "dark paws with short blunt claws"
        val voice = CARD_ANIMAL_VOICES[species] ?:
            "soft natural animal sounds, no human speech"
        val segments = listOf(
            "species" to "$name, a young $species",
            "size" to size, "fur" to fur,
            "face" to if (species in listOf("dolphin", "fish", "bird"))
                "smooth rounded head" else "face with darker muzzle",
            "ears" to ear, "tail" to tail, "marking" to marking,
            "eyes" to eyes, "paws" to paws, "voice" to voice,
            "gesture" to rng.pick(listOf(
                "tilts head left at new things",
                "checks over one shoulder twice",
                "watches two seconds before deciding"))
        )
        return CharacterCard(assembleCard(custom, segments),
            "$name — $fur, $ear, $marking", fur, marking, null, "animal", name)
    }

    private fun robotCard(rng: Rng, name: String, hero: String,
                          custom: String = ""): CharacterCard {
        val body = rng.pick(CARD_ROBOT_BODIES)
        val head = rng.pick(CARD_ROBOT_HEADS)
        val eyes = rng.pick(CARD_ROBOT_EYES)
        val limbs = rng.pick(CARD_ROBOT_LIMBS)
        val lights = rng.pick(CARD_ROBOT_LIGHTS)
        val damage = rng.pick(CARD_ROBOT_DAMAGE)
        val voice = rng.pick(CARD_ROBOT_VOICES)
        val segments = listOf(
            "species" to "$name, a small household robot",
            "size" to "70 cm tall",
            "body" to body, "head" to head, "eyes" to eyes,
            "limbs" to limbs, "lights" to lights, "damage" to damage,
            "voice" to voice,
            "gesture" to rng.pick(listOf(
                "tilts the whole head left when puzzled",
                "raises both hands before apologising",
                "rocks side to side once before moving"))
        )
        return CharacterCard(assembleCard(custom, segments),
            "$name — $body, $eyes, $lights", body, lights, null, "robot", name)
    }

    private fun supportingCard(rng: Rng, other: String,
            protagonist: CharacterCard,
            protagonistName: String): CharacterCard {
        val low = other.lowercase()
        val gender: String; val label: String; val ages: List<Int>
        val names: List<String>
        when {
            "grandmother" in low || "old woman" in low -> {
                gender = "female"; label = "grandmother"
                ages = (68..81).toList(); names = CARD_SUPPORT_NAMES_FEMALE }
            "grandfather" in low || "old man" in low || "fisherman" in low -> {
                gender = "male"; label = "old man"
                ages = (66..79).toList(); names = CARD_SUPPORT_NAMES_MALE }
            "granddaughter" in low || "girl" in low -> {
                gender = "female"; label = "girl"
                ages = (8..12).toList(); names = CARD_SUPPORT_NAMES_CHILD_FEMALE }
            "boy" in low || "kid" in low -> {
                gender = "male"; label = "boy"
                ages = (9..14).toList(); names = CARD_SUPPORT_NAMES_CHILD_MALE }
            "sister" in low -> {
                gender = "female"; label = "older sister"
                ages = (16..23).toList(); names = CARD_SUPPORT_NAMES_FEMALE }
            "wife" in low || "woman" in low || "mother" in low -> {
                gender = "female"; label = "woman"
                ages = (28..45).toList(); names = CARD_SUPPORT_NAMES_FEMALE }
            "coach" in low -> {
                gender = "male"; label = "coach"
                ages = (38..53).toList(); names = CARD_SUPPORT_NAMES_MALE }
            "stranger" in low -> {
                gender = if (protagonist.gender == "female") "male" else "female"
                label = if (gender == "female") "woman" else "man"
                ages = (24..35).toList()
                names = if (gender == "female") CARD_SUPPORT_NAMES_FEMALE
                        else CARD_SUPPORT_NAMES_MALE }
            else -> {
                gender = "male"; label = "man"
                ages = (30..51).toList(); names = CARD_SUPPORT_NAMES_MALE }
        }
        val name = rng.pick(names.filter { it != protagonistName }
            .ifEmpty { names })
        val avoid = protagonist.hair + " " + protagonist.top
        return humanCard(rng, name, other, "drama",
            if (gender == "female") "she" else "he", low,
            avoidText = avoid,
            ageGender = Triple(gender, label, ages), roleLabel = label)
    }

    private fun compactPromptText(text: String, name: String, hero: String,
            other: String, supportName: String, placeShort: String,
            time: String, maxWords: Int? = null): String {
        var out = text
        val otherCap = other.replaceFirstChar { it.uppercase() }
        out = out.replace(otherCap, supportName).replace(other, supportName)
        out = out.replace("$name, $hero,", name)
        out = out.replace("$name ($hero)", name)
        out = out.replace(hero, name)
        out = out.replace("at $placeShort", "there")
        out = out.replace(placeShort, "the place")
        out = out.replace("in the $time", "")
        out = out.replace("close at hand", "in hand")
        out = out.replace("just entering frame", "entering")
        out = out.replace("not yet in frame", "off-screen")
        out = out.replace(Regex("\\s+"), " ").trim()
            .replace(" ,", ",").replace(" .", ".")
        if (maxWords != null && words(out) > maxWords) {
            out = out.split(" ").filter { it.isNotBlank() }
                .take(maxWords).joinToString(" ").trimEnd(',', ';')
            val cut = maxOf(out.lastIndexOf(","), out.lastIndexOf(" — "))
            if (cut > out.length * 0.55) out = out.substring(0, cut)
                .trimEnd(',', ';')
        }
        return out.trimEnd('.')
    }

    private val PROTAGONISTS = listOf(Triple("old man", "the old man", "he"), Triple("old woman", "the old woman", "she"), Triple("grandmother", "the grandmother", "she"), Triple("grandfather", "the grandfather", "he"), Triple("monkey", "the monkey", "he"), Triple("cat", "the cat", "she"), Triple("dog", "the dog", "he"), Triple("goat", "the goat", "she"), Triple("dolphin", "the dolphin", "she"), Triple("elephant", "the elephant", "he"), Triple("fox", "the fox", "he"), Triple("rabbit", "the rabbit", "she"), Triple("donkey", "the donkey", "he"), Triple("horse", "the horse", "he"), Triple("lion", "the lion", "he"), Triple("tiger", "the tiger", "he"), Triple("bear", "the bear", "he"), Triple("deer", "the deer", "she"), Triple("bird", "the bird", "she"), Triple("fish", "the fish", "she"), Triple("robot", "the little robot", "it"), Triple("alien", "the alien", "it"), Triple("batsman", "the young batsman", "he"), Triple("cricketer", "the cricketer", "he"), Triple("runner", "the runner", "she"), Triple("player", "the player", "he"), Triple("cook", "the cook", "he"), Triple("chef", "the chef", "she"), Triple("driver", "the bus driver", "he"), Triple("fisherman", "the fisherman", "he"), Triple("farmer", "the farmer", "he"), Triple("teacher", "the teacher", "she"), Triple("dancer", "the dancer", "she"), Triple("singer", "the singer", "she"), Triple("king", "the king", "he"), Triple("queen", "the queen", "she"), Triple("prince", "the prince", "he"), Triple("princess", "the princess", "she"), Triple("witch", "the witch", "she"), Triple("wizard", "the wizard", "he"), Triple("strangers", "one of the two strangers", "he"), Triple("stranger", "the stranger", "he"), Triple("boy", "the boy", "he"), Triple("girl", "the girl", "she"), Triple("child", "the child", "they"), Triple("kid", "the kid", "they"), Triple("woman", "the woman", "she"), Triple("man", "the man", "he"), Triple("mother", "the mother", "she"), Triple("father", "the father", "he"), Triple("sister", "the sister", "she"), Triple("brother", "the brother", "he"), Triple("friend", "the friend", "they"))
    private val PLACES = listOf(Triple("haveli", "the old haveli", "an old haveli with a cracked courtyard, one staircase nobody uses, and doors that swell shut in the damp"), Triple("market", "the market", "a crowded market, crates stacked three high, a tea stall at the corner with a dented kettle"), Triple("bazaar", "the bazaar", "a narrow bazaar lane, sacks of lentils open to the air, one ceiling fan turning too slowly"), Triple("bakery", "the bakery", "a small bakery before opening, flour on the step, trays cooling by the shutter"), Triple("tea stall", "the tea stall", "a tea stall with four plastic stools, a kettle that never quite stops steaming"), Triple("cricket", "the cricket ground", "a dusty cricket ground, rope boundary sagging, one sightscreen with a torn corner"), Triple("stadium", "the stadium", "a small stadium, concrete steps, flags tied to the railing with string"), Triple("cook", "the kitchen", "a small kitchen, two chairs, one window over the sink, a clock that ticks too loud"), Triple("kitchen", "the kitchen", "a small kitchen, two chairs, one window over the sink, a clock that ticks too loud"), Triple("mountain", "the mountain path", "a stone path above a mountain village, one bent pine, washing lines below"), Triple("village", "the village", "a village lane at first light, smoke coming straight up from three chimneys"), Triple("river", "the riverbank", "a riverbank with flat stones, a rope tied to a stump, nets drying on a fence"), Triple("sea", "the shore", "a grey shore, boats pulled up on the sand, gulls arguing over nothing"), Triple("ocean", "the shore", "a grey shore, boats pulled up on the sand, gulls arguing over nothing"), Triple("forest", "the forest edge", "a forest edge, cut logs stacked badly, a thermos left on a stump"), Triple("school race", "the school track", "a school running track, chalk lines half washed away, one broken hurdle"), Triple("race", "the school track", "a school running track, chalk lines half washed away, one broken hurdle"), Triple("school", "the school gate", "a school gate with peeling paint, a bell somewhere inside, dust on the step"), Triple("station", "the station platform", "a railway platform, tea steam, a man asleep on his own bag"), Triple("bus", "the bus stop", "a bus stop outside a shuttered pharmacy, a puddle from last night's rain"), Triple("office", "the office gate", "an office gate with a guard's plastic chair, scooters parked in a crooked row"), Triple("city", "the city street", "a city street with a broken signal, rickshaws arguing in short horn bursts"), Triple("rooftop", "the rooftop", "a flat rooftop, a water tank, pigeons, the whole street below in shadow"), Triple("farm", "the farm", "a small farm, mud to the ankle after rain, one crow watching everything"), Triple("field", "the field", "a terraced field, wet earth, a scarecrow wearing somebody's old shirt"), Triple("desert", "the desert track", "a desert track, one thorn tree, heat coming off the stones"), Triple("island", "the island jetty", "a small island jetty, crates of fish, a boat knocking against the posts"), Triple("cave", "the cave mouth", "a cave mouth in the hillside, cool air breathing out of it, loose stones at the lip"), Triple("palace", "the palace steps", "palace steps worn smooth in the middle, guards pretending not to be bored"), Triple("planet", "the strange planet", "a strange planet, red dust, rocks like broken teeth, two moons too close together"), Triple("space", "the space station", "a cramped space station, cables taped to the wall, one window full of stars"), Triple("hospital", "the hospital corridor", "a hospital corridor, a trolley with one squeaky wheel, relatives asleep on benches"), Triple("bridge", "the bridge", "an old bridge, planks that give a little, the river loud underneath"), Triple("lake", "the lake shore", "a lake shore, reeds, a boat upside down on the grass"), Triple("house", "the house", "a small house, two rooms, a veranda with a ceiling fan and a plate of biscuits nobody is eating"), Triple("home", "the house", "a small house, two rooms, a veranda with a ceiling fan and a plate of biscuits nobody is eating"), Triple("street", "the street", "a quiet street outside a closed shop, one streetlight buzzing"), Triple("garden", "the garden", "a walled garden, a tap that drips, marigolds in paint tins"))
    private val PROPS = listOf(Triple("phone", "phone", "a cracked blue phone with a cartoon sticker on the back"), Triple("cricket", "cricket bat", "a cricket bat with tape round the toe and a grip worn smooth"), Triple("bat", "cricket bat", "a cricket bat with tape round the toe and a grip worn smooth"), Triple("ball", "ball", "a scuffed tennis ball, half its felt gone"), Triple("trophy", "trophy", "a small trophy with one handle bent"), Triple("fly", "paper plane", "a paper plane folded from a maths worksheet, one wing bent"), Triple("race", "running shoes", "running shoes with one lace shorter than the other"), Triple("bakery", "bread tray", "a tray of bread rolls, one already missing"), Triple("plane", "paper plane", "a paper plane folded from a maths worksheet, one wing bent"), Triple("kite", "kite", "a kite made from a shopping bag and two thin sticks"), Triple("climb", "rope", "a coil of rope with three knots in the wrong places"), Triple("rescue", "rope", "a wet rope with a frayed end, smelling of river water"), Triple("net", "net", "a fishing net with a hole mended in red thread"), Triple("cook", "steel pot", "a dented steel pot with a lid that rattles"), Triple("kitchen", "steel pot", "a dented steel pot with a lid that rattles"), Triple("key", "key", "a house key on a blue string"), Triple("lamp", "lamp", "a brass lamp with a cracked glass shade"), Triple("torch", "torch", "a torch that works only if you shake it"), Triple("cup", "cup", "a chipped enamel cup nobody will throw away"), Triple("chair", "chair", "a plastic chair with one cracked leg"), Triple("umbrella", "umbrella", "an umbrella with one rib bent the wrong way"), Triple("bicycle", "bicycle", "a bicycle with a bell that rings by itself on bumps"), Triple("boat", "boat", "a wooden boat with paint peeling off the bow"), Triple("book", "book", "a book with soft corners and a bus ticket for a bookmark"), Triple("letter", "letter", "a folded letter with soft corners"), Triple("ring", "ring", "a plain ring kept in a matchbox"), Triple("cake", "cake", "a small cake in a tin, icing slightly lopsided"), Triple("bread", "bread tray", "a tray of bread rolls, one already missing"), Triple("camera", "camera", "an old camera with a strap held by a safety pin"), Triple("guitar", "guitar", "a guitar with one string newer than the rest"), Triple("sword", "sword", "a blunt practice sword with a taped grip"), Triple("bag", "bag", "a school bag with one strap repaired in green thread"), Triple("map", "map", "a hand-drawn map, wrong in two places"), Triple("clock", "clock", "a wall clock that ticks too loud"), Triple("mirror", "mirror", "a mirror with a crack in one corner"), Triple("doll", "doll", "a cloth doll with one button eye"), Triple("seed", "seedling", "a seedling in a cut plastic bottle"), Triple("plant", "seedling", "a seedling in a cut plastic bottle"), Triple("egg", "egg", "a single egg carried in a handkerchief"), Triple("basket", "basket", "a basket with a handle wrapped in cloth"), Triple("bucket", "bucket", "a wooden bucket that leaks from one corner"), Triple("scarf", "scarf", "a red scarf with a loose thread at the end"), Triple("shoes", "shoes", "scuffed shoes, one lace shorter than the other"), Triple("tape", "tape", "a roll of silver tape, nearly finished"))
    private val TIMES = listOf(
        "midnight",
        "night",
        "dawn",
        "morning",
        "afternoon",
        "evening",
        "sunset",
        "dusk"
    )
    private val KIND_TIME = mapOf("horror" to "night", "romance" to "evening", "sports" to "afternoon", "animal" to "morning", "child" to "morning", "city" to "morning", "nature" to "morning", "scifi" to "evening", "comedy" to "morning", "drama" to "evening")
    private val TIME_LIGHT = mapOf("midnight" to "one bulb and a lot of dark; light comes from a single side and stays there", "night" to "streetlight and window light only, same side in every shot so cuts match", "dawn" to "thin first light, long shadows, the sky pale before it turns blue", "morning" to "flat early light in shot 1, harder by shot 3, same direction throughout", "afternoon" to "hard afternoon light, short shadows, dust visible in it", "evening" to "light going thin and warm, longer shadows each shot, same side throughout", "sunset" to "low orange light dropping a little more each shot, same side throughout", "dusk" to "blue-grey dusk, windows starting to light up behind the action")
    private val GOAL_EXPANSIONS = mapOf("cook" to "cook a proper meal without burning it", "fly" to "fly, just once, before school and sensible adults", "climb" to "climb to the top of the mountain path before the light goes", "swim" to "swim across without stopping or panicking", "win" to "win, properly, with everybody watching", "run" to "run the whole way without stopping", "dance" to "dance in front of people without freezing", "sing" to "sing the whole song without the voice cracking", "drive" to "drive across the city without one mistake", "play" to "play properly, not just make up the numbers")
    private data class KindCfg(
        val names: List<String>, val others: List<String>,
        val places: List<Pair<String, String>>, val props: List<Pair<String, String>>,
        val palettes: List<String>, val sounds: String, val themes: List<String>,
        val fear: String, val habit: String,
        val dialogue: List<List<Triple<String, String, String>>>
    )
    private val KINDS: Map<String, KindCfg> = mapOf(
        "animal" to KindCfg(
            names = listOf(
        "Chotu",
        "Mithu",
        "Golu",
        "Pip"
    ), others = listOf(
        "the tea-stall man",
        "a woman with a shopping bag",
        "the orange seller"
    ),
            places = listOf("the market" to "a crowded market, crates stacked three high, a tea stall at the corner", "the bazaar lane" to "a narrow bazaar lane, sacks of lentils open to the air"), props = listOf("banana bunch" to "a bunch of small bananas tied with string", "red cup" to "a red plastic cup with teeth marks on the rim"),
            palettes = listOf(
        "orange crates, green banana leaves, dusty blue shutters",
        "tomato red, sackcloth brown, tea-stall silver"
    ), sounds = "scooter horns, a radio playing too loud, crates scraping on concrete, somebody calling out prices",
            themes = listOf(
        "Trouble is easy to start and awkward to put back.",
        "Being quick isn't the same as being clever."
    ), fear = "the big broom by the stall, and hands that grab instead of offer", habit = "checks over one shoulder twice before touching anything that isn't {poss}",
            dialogue = listOf(
                listOf(Triple("other", "Hey. Hey! That's not— put that {prop_short} down!", "startled, then annoyed"), Triple("other", "Oi! I saw that. Everybody saw that, {name}.", "pointing, half laughing")),
                listOf(Triple("other", "Stop {obj}! No, don't grab— just, somebody, the {prop_short}!", "out of breath"), Triple("other", "{name}! Come back here, you little— oh, he's fast.", "shouting, then giving up")),
                listOf(Triple("other", "Trade you. {prop_cap} for a banana. That's fair, isn't it?", "quiet, coaxing"), Triple("other", "Easy. Easy. Nobody's chasing you now, see?", "hands open, not moving")),
                listOf(Triple("other", "See? Wasn't so hard. Don't look at me like that, you started it.", "trying not to laugh"), Triple("other", "There. Was the {prop_short} worth all that running?", "dry, fond despite herself")),
                listOf(Triple("other", "Same time tomorrow, then. I'll keep the {prop_short} in my pocket.", "to nobody in particular"), Triple("other", "Go on, then. And {name}— next time, ask.", "waving {obj} off"))
            )
        ),
        "child" to KindCfg(
            names = listOf(
        "Ayan",
        "Bilal",
        "Sana",
        "Rafi"
    ), others = listOf(
        "the older sister",
        "a neighbour boy with a football",
        "grandmother, calling from the doorway"
    ),
            places = listOf("the mountain path" to "a stone path above a mountain village, one bent pine, washing lines below", "the flat roof" to "the flat roof of a village house, a water tank, pigeons, the valley still in shadow"), props = listOf("paper plane" to "a paper plane folded from a maths worksheet, one wing bent", "red scarf" to "a red scarf with a loose thread at the end"),
            palettes = listOf(
        "cold blue shadow, one red jacket, pale morning sky",
        "stone grey, pine green, washing-line white"
    ), sounds = "wind in the pine, a distant school bell, goats, somebody chopping wood two houses down",
            themes = listOf(
        "Wanting a big thing usually starts with a small, silly try.",
        "Nobody claps. It still counts."
    ), fear = "being laughed at, and a torn sleeve found before it can be hidden", habit = "counts steps under {poss} breath when nervous, and loses count at eleven",
            dialogue = listOf(
                listOf(Triple("name", "Okay. That one didn't count. The wind wasn't ready.", "to {obj}self, serious"), Triple("name", "Right. One more. Properly this time, watch.", "to nobody, determined")),
                listOf(Triple("name", "Did you see— it turned! It actually— wait, come back.", "shouting, then running"), Triple("name", "Yes! No— wait. {prop_cap}, don't go down there!", "joy turning into panic")),
                listOf(Triple("other", "School. Now. And tie that shoe, you'll fall and then where's your {goal_verb}?", "not unkind, just tired of repeating it"), Triple("other", "{name}. Bag. Gate. In that order, please.", "from the doorway, arms folded")),
                listOf(Triple("name", "I'm not {goal_ing}, I'm just— okay, a little bit {goal_ing}!", "breathless, delighted"), Triple("name", "Don't tell Amma. Seriously, don't— okay, tell her a little.", "grinning, out of breath")),
                listOf(Triple("other", "You're late. Again. What is that {prop_short} doing in your pocket?", "from inside the gate, already knowing"), Triple("other", "Hm. Dust on your shoes, {prop_short} in your pocket. Busy morning?", "dry, which means she knows"))
            )
        ),
        "city" to KindCfg(
            names = listOf(
        "Imran",
        "Nadia",
        "Kamran",
        "Farah"
    ), others = listOf(
        "the tea boy, maybe fourteen",
        "an old woman with two heavy bags",
        "the bus conductor, chewing a pen"
    ),
            places = listOf("the bus stop" to "a bus stop outside a shuttered pharmacy, a puddle from last night's rain", "the station platform" to "a railway platform at 8:03, tea steam, a man asleep on his own bag"), props = listOf("chipped mug" to "a chipped enamel mug he refuses to throw away", "umbrella" to "an umbrella with one rib bent the wrong way"),
            palettes = listOf(
        "wet asphalt grey, rickshaw yellow, pharmacy green",
        "platform concrete, tea brown, signal red"
    ), sounds = "brakes, a kettle whistle, announcements nobody can quite hear, pigeons under the roof",
            themes = listOf(
        "Most days are won by small margins and other people's kindness.",
        "Being late is a story you tell with your shoes."
    ), fear = "the manager's polite smile, the one that means a warning letter", habit = "checks {poss} pocket for keys three times, then checks again at the gate",
            dialogue = listOf(
                listOf(Triple("name", "For that distance? Bhai, I could walk and still— no. Thank you.", "polite through {poss} teeth"), Triple("name", "Eight o'clock already? No, that's— okay, that's real.", "staring at the phone")),
                listOf(Triple("other", "This way. Quickly, before that one decides to move.", "calm, like traffic is weather"), Triple("other", "Not that bus, beta. It never stops. It enjoys not stopping.", "matter of fact")),
                listOf(Triple("name", "Meeting moved. Half an hour. I ran for— of course it moved.", "half laughing, half not"), Triple("other", "Drink. You can't be late and thirsty, pick one.", "putting the cup in {poss} hand")),
                listOf(Triple("other", "Now {subj} walks like a king. Five minutes ago, a goat.", "calling after {obj}, fond"), Triple("name", "I'm not running. I'm walking with purpose. There's a difference.", "not convincing anyone")),
                listOf(Triple("name", "Morning. Traffic wasn't— it was fine. Fine.", "deadpan, to the guard"), Triple("name", "Eight fifty-two. See? Practically early. Don't write that down.", "straightening {poss} shirt"))
            )
        ),
        "nature" to KindCfg(
            names = listOf(
        "Old Karim",
        "Marta",
        "Yusuf",
        "Elena"
    ), others = listOf(
        "a granddaughter with dry socks in a plastic bag",
        "a neighbour who owes a favour"
    ),
            places = listOf("the riverbank" to "a riverbank with flat stones, a rope tied to a stump, nets drying on a fence", "the terraced field" to "a terraced field after rain, mud to the ankle, one crow watching everything"), props = listOf("steel thermos" to "a dented steel thermos with tea gone lukewarm", "wooden bucket" to "a wooden bucket that leaks from one corner"),
            palettes = listOf(
        "river green, mud brown, a faded blue shirt",
        "wet stone, crow black, last light on the water"
    ), sounds = "water over stones, a crow, wind starting up, distant thunder that may be a truck",
            themes = listOf(
        "Work done slowly is still work done.",
        "The weather doesn't care, so you plan around it."
    ), fear = "slipping where nobody would hear, and being told to rest like an invalid", habit = "talks to the tools while working, short sentences, mostly complaints",
            dialogue = listOf(
                listOf(Triple("name", "Rain by ten. Fine. We finish by nine, then.", "to the {prop_short}, the sky, nobody"), Triple("name", "You hear that? That's weather making promises again.", "squinting up")),
                listOf(Triple("other", "You said you'd wait. You never wait. Here, dry socks.", "scolding, already helping"), Triple("name", "I was waiting. This is me waiting, with my hands busy.", "not looking up")),
                listOf(Triple("name", "I loosened it for you. That's what happened.", "not convincing anyone"), Triple("other", "Four seconds. That knot took me four seconds, {name}.", "without comment, which is its own comment")),
                listOf(Triple("other", "It's cold. The tea. You always say it's fine and it's always cold.", "fond, matter of fact"), Triple("name", "Cold tea, warm work. That's the correct order.", "pouring anyway")),
                listOf(Triple("name", "Nine o'clock. Told the {place_short} we'd finish by nine.", "satisfied, to the rain"), Triple("other", "You told the {place_short}. And it listened. Imagine that.", "dry, walking beside {obj}"))
            )
        ),
        "scifi" to KindCfg(
            names = listOf(
        "Bibi",
        "Pico",
        "Noon"
    ), others = listOf(
        "a girl of about nine, missing one front tooth",
        "the building guard, half asleep"
    ),
            places = listOf("the stairwell" to "a small apartment building stairwell, one flickering tube light, shoes outside every door", "the repair shop" to "a repair shop after closing, shelves of chargers, one fan ticking"), props = listOf("charging cable" to "a charging cable with tape wrapped around the bend", "cat sticker" to "a sticker of a cat on its chest panel, half peeled"),
            palettes = listOf(
        "stairwell cream, tube-light green, one red battery dot",
        "rooftop grey, tank blue, evening orange"
    ), sounds = "servo whine, a ticking fan, somebody's TV through a wall, a low-battery beep",
            themes = listOf(
        "Asking for help is also a kind of navigation.",
        "Small machines have long days too."
    ), fear = "the stairs, and the update screen it keeps postponing", habit = "says 'sorry' to furniture it bumps into, then corrects itself, too late",
            dialogue = listOf(
                listOf(Triple("other", "You're trying to {goal_verb} again? On that battery?", "delighted, unhelpful"), Triple("name", "Battery at nine percent. This is fine. This is— not fine.", "head tilted, calculating")),
                listOf(Triple("name", "Excuse me. Sorry. The {prop_short} was— sorry. I fixed it. Mostly.", "polite, glitching slightly"), Triple("other", "{name}, that's the third time you've apologised to the stairs.", "sitting down in the way")),
                listOf(Triple("other", "How much have you got? And don't say 'sufficient', you always say that.", "suddenly serious"), Triple("name", "Sufficient. Approximately. In a hopeful sense.", "not meeting her eyes")),
                listOf(Triple("name", "Thank you. I was going to ask. I was practising asking.", "quiet, a bit ashamed"), Triple("other", "You were going to {goal_verb} on nine percent. Unbelievable.", "plugging in the cable")),
                listOf(Triple("other", "Same time tomorrow. I'll bring the good socket.", "calling after it"), Triple("name", "Twenty percent. I shall {goal_verb} like a professional now.", "standing straighter"))
            )
        ),
        "comedy" to KindCfg(
            names = listOf(
        "Pappu",
        "Chacha",
        "Bunty",
        "Rani"
    ), others = listOf(
        "the wife, arms folded",
        "a neighbour kid filming on a phone"
    ),
            places = listOf("the courtyard" to "a small courtyard, one plastic chair, a bucket, laundry overhead dripping now and then", "the kitchen" to "a kitchen at 7 in the morning, kettle on, toast already a bit burnt"), props = listOf("silver tape" to "a roll of silver tape, nearly finished", "screwdriver" to "a screwdriver with a melted handle"),
            palettes = listOf(
        "courtyard whitewash, plastic-chair blue, tape silver",
        "kitchen cream, burnt-toast brown, kettle black"
    ), sounds = "a dripping tap, pigeons, a pressure cooker starting up next door",
            themes = listOf(
        "Confidence is not a tool. Tape is a tool.",
        "Every fix creates a smaller, funnier problem."
    ), fear = "his wife's silence, which is worse than shouting", habit = "explains the plan out loud, confidently, right before it goes wrong",
            dialogue = listOf(
                listOf(Triple("name", "Ten minutes. Nobody will even know. Watch.", "to the {place_short} at large"), Triple("name", "This {prop_short} has never failed me. Once. Twice, maximum.", "already taping")),
                listOf(Triple("other", "Don't. Whatever you're about to say, don't say 'fixed'.", "flat, experienced"), Triple("name", "It's not fixed. It's... structurally encouraged.", "arms out for balance")),
                listOf(Triple("name", "This is the strong way. Engineers do it like this. Probably.", "for the camera"), Triple("other", "Are you filming this? Film the {prop_short} part, that's the best bit.", "to the neighbour kid")),
                listOf(Triple("other", "Hm. One day. It'll last one day.", "almost impressed, hiding it"), Triple("name", "It holds. It actually— nobody move. Nobody breathe near it.", "pointing, speechless")),
                listOf(Triple("name", "Send me that video. For... records.", "casual, not casual at all"), Triple("other", "Tea's ready, engineer. Sit in your {prop_short} throne carefully.", "dry"))
            )
        ),
        "drama" to KindCfg(
            names = listOf(
        "Hassan",
        "Maryam",
        "Tariq",
        "Ayesha"
    ), others = listOf(
        "the sister, who already knows",
        "an old friend at the gate"
    ),
            places = listOf("the kitchen" to "a small kitchen, two chairs, one window over the sink, evening light going thin", "the veranda" to "a veranda with a ceiling fan and a plate of biscuits nobody is eating"), props = listOf("second cup" to "a second cup, poured out of habit", "folded letter" to "a folded letter with soft corners"),
            palettes = listOf(
        "kitchen cream, tea amber, window blue",
        "veranda shade, biscuit gold, fan-shadow grey"
    ), sounds = "a fan, a spoon against a cup, traffic far off, a clock that ticks too loud",
            themes = listOf(
        "Most apologies arrive as small actions first.",
        "Listening is harder than the speech you rehearsed."
    ), fear = "the pause after speaking, and what might fill it", habit = "makes tea when a conversation gets hard, whether anyone asked or not",
            dialogue = listOf(
                listOf(Triple("name", "Tea's made. It's— I made too much, that's all.", "to the doorway, too casual"), Triple("name", "You're early. Or I'm— the {prop_short} is still warm, anyway.", "caught out")),
                listOf(Triple("other", "Don't do the speech. Just... say the actual thing.", "quiet, not cruel"), Triple("other", "You rehearsed that, didn't you. I can hear the rehearsing.", "not unkindly")),
                listOf(Triple("name", "I was wrong. That's it. That's the whole— yeah.", "unfinished, honest"), Triple("name", "About the {prop_short}. And the rest. Mostly the rest.", "looking at the window")),
                listOf(Triple("other", "You always break it uneven. Every single time.", "fond, despite herself"), Triple("name", "Bigger half's yours. It was always— just take it.", "pushing the plate an inch")),
                listOf(Triple("other", "Same time next week. I'll bring the biscuits. Yours are stale.", "dry, which means yes"), Triple("name", "Next week, then. I'll keep the {prop_short} where it belongs.", "at the door, lighter"))
            )
        ),
        "horror" to KindCfg(
            names = listOf(
        "Zainab",
        "Arham",
        "Meera",
        "Kabir"
    ), others = listOf(
        "her grandmother, downstairs with the radio on",
        "a cousin who laughs too loud at scary things"
    ),
            places = listOf("the old haveli" to "an old haveli with a cracked courtyard, one staircase nobody uses, doors that swell shut in the damp", "the empty house" to "an empty house at the end of the lane, one window lit, curtains from another decade"), props = listOf("torch" to "a torch that works only if you shake it", "brass key" to "a brass key, cold even indoors"),
            palettes = listOf(
        "damp plaster, torch yellow, courtyard black",
        "dust grey, one lit window, deep blue night"
    ), sounds = "a ceiling fan ticking, pipes cooling, a radio downstairs, silence that has a texture",
            themes = listOf(
        "Some doors are shut for ordinary reasons. Checking is still brave.",
        "Fear gets smaller when you name the exact sound."
    ), fear = "the sound upstairs stopping the moment anyone listens properly", habit = "counts the stairs under {poss} breath and always gets a different number",
            dialogue = listOf(
                listOf(Triple("name", "Did you hear that? No, don't say 'hear what', you heard it.", "whispering, {prop_short} raised"), Triple("other", "It's the pipes. It's always the pipes. ...That wasn't pipes.", "trying to sound bored")),
                listOf(Triple("name", "I'm not going up there alone. I'm also not— okay, behind me.", "one step at a time"), Triple("other", "{name}. If this is a joke, it's a bad one. Say it's a joke.", "not laughing now")),
                listOf(Triple("name", "Hello? We're— nobody's angry. We just want the {prop_short} back.", "to the dark, politely"), Triple("other", "Don't talk to it. Why are you talking to it like a guest?", "hissing")),
                listOf(Triple("name", "There. There it is again. That's not a pipe, that's a footstep.", "frozen, pointing"), Triple("other", "Okay. Okay. Downstairs. Now. We'll be brave tomorrow.", "already backing away")),
                listOf(Triple("other", "We never speak of the {place_short} stairs again. Agreed?", "downstairs, radio loud again"), Triple("name", "Agreed. But I'm keeping the {prop_short}. Just in case.", "still listening upward"))
            )
        ),
        "romance" to KindCfg(
            names = listOf(
        "Daniyal",
        "Mahnoor",
        "Sameer",
        "Iqra"
    ), others = listOf(
        "the stranger across the table",
        "the tea-stall man, pretending not to listen"
    ),
            places = listOf("the tea stall" to "a tea stall with four plastic stools, a kettle that never quite stops steaming", "the bookshop corner" to "a bookshop corner, one stool, rain starting on the awning"), props = listOf("second cup" to "a second cup of tea, going cold", "bus ticket" to "a bus ticket used as a bookmark, route long finished"),
            palettes = listOf(
        "tea amber, awning green, evening blue",
        "bookshop brown, rain grey, one warm lamp"
    ), sounds = "a kettle, cups on saucers, traffic softening, somebody's radio two shops down",
            themes = listOf(
        "Most love stories start as an excuse to stay five more minutes.",
        "Honesty is just flirting with the jokes taken out."
    ), fear = "saying the real thing and watching the other person check the time", habit = "stirs tea that has no sugar in it, just to have something to do with {poss} hands",
            dialogue = listOf(
                listOf(Triple("other", "You always sit here? Or is today my lucky— sorry. That was a line.", "catching the words too late, embarrassed"), Triple("name", "Is this seat— I mean, the {prop_short} is yours, I just— hi.", "starting three sentences at once")),
                listOf(Triple("name", "I don't even like tea this sweet. I've had three cups. For the company.", "honest before thinking"), Triple("other", "You keep looking at the {prop_short} like it owes you money.", "teasing, gently")),
                listOf(Triple("other", "Okay, real question. Why do you actually come to {place_short}?", "quieter now"), Triple("name", "Can I say something that isn't a joke? It might come out wrong.", "hands round the cup")),
                listOf(Triple("name", "I come here hoping you'll be here. That's— yeah. That's the thing.", "plainly, at last"), Triple("other", "Took you long enough. The {prop_short} went cold twice.", "smiling into the cup")),
                listOf(Triple("other", "Same time tomorrow? I'll order the {prop_short}. You just show up.", "standing, not leaving yet"), Triple("name", "Tomorrow. And I'll say the thing first this time. Probably.", "grinning, relieved"))
            )
        ),
        "sports" to KindCfg(
            names = listOf(
        "Shahid",
        "Hamza",
        "Fatima",
        "Usman"
    ), others = listOf(
        "the coach, cap in hand",
        "an older teammate who has seen this exact moment before"
    ),
            places = listOf("the cricket ground" to "a dusty cricket ground, rope boundary sagging, one sightscreen with a torn corner", "the school track" to "a school running track, chalk lines half washed away, one broken hurdle"), props = listOf("cricket bat" to "a cricket bat with tape round the toe and a grip worn smooth", "scuffed ball" to "a scuffed tennis ball, half its felt gone"),
            palettes = listOf(
        "dust gold, rope white, shirt green",
        "track red, chalk white, afternoon blue"
    ), sounds = "a crowd that gasps as one person, studs on dust, a vendor calling out, one drum somewhere",
            themes = listOf(
        "Nerves are just caring, arriving early.",
        "One ball at a time is not a slogan. It is instructions."
    ), fear = "the whole ground going quiet in the wrong way", habit = "taps the {prop_short} twice and breathes out before anything important",
            dialogue = listOf(
                listOf(Triple("other", "Last chance, {name}. Don't be a hero. Be steady, be exact.", "cap in hand, calm on purpose"), Triple("name", "One chance. I've done harder sums in exams. Probably.", "tapping the {prop_short}, not calm")),
                listOf(Triple("name", "Watch the ball. Just the ball. Not the crowd, not the— ball.", "under {poss} breath"), Triple("other", "Watch the start, not the crowd. The start is where it goes wrong.", "from the boundary, urgent")),
                listOf(Triple("other", "Wait— wait. Oh, that's good. That is actually good.", "half the ground standing"), Triple("name", "I didn't mean— okay, I meant it. I meant that completely.", "staring at where it went")),
                listOf(Triple("name", "One more. Just one clean one. {prop_cap}, don't fail me now.", "breathing out slowly"), Triple("other", "{name}! Eyes on it! This is the one, this is—", "shouting over the crowd")),
                listOf(Triple("other", "You did it. You actually— somebody get {name} some water!", "laughing, cap in the air"), Triple("name", "We won? Check it again. Check— we actually won!", "arms raised, disbelieving"))
            )
        )
    )
    private val BEAT_VARIANTS: List<List<List<String>>> = listOf(
        listOf(
            listOf("first look", "{name}, {hero}, is already at {place_short} when we find {obj}, {prop_def} close at hand", "{subj_cap} studies {place_short} the way you study a locked door, looking for the one loose part", "something small changes — a sound, a movement — and {name} decides: today, {goal}", "alert, a little too still, eyes moving before the head does", "wide shot of {place_short}, slow push-in to {name}", "{name} at {place_short}, {prop_def} in hand, decision made, {other} just entering frame"),
            listOf("the moment before", "at {place_short}, {name} turns {prop_def} over twice, like it might have instructions on the back", "{other} watches from a few steps away and says nothing, which says plenty", "{name} breathes out, squares up to {place_short}, and starts: {goal}", "nervous energy in the hands, chin up to hide it", "medium shot at shoulder height, {prop_short} in the foreground", "{name} squared up at {place_short}, {prop_def} ready, {other} watching"),
            listOf("no way back", "{name} arrives at {place_short} carrying {prop_def} and the look of someone who rehearsed this", "the rehearsal lasts four seconds; {place_short} has other ideas, starting with {obstacle}", "{subj_cap} adjusts, grips {prop_def} tighter, and goes anyway: {goal}", "hopeful first, then the small embarrassed reset", "tracking shot following {name} into {place_short}", "{name} committed at {place_short}, {prop_def} gripped tight, {obstacle} already in the way")
        ),
        listOf(
            listOf("first attempt", "{name} makes the first real try at {place_short}, {prop_def} doing half the work", "it nearly works; for two seconds {goal} looks actually possible", "then {obstacle} arrives on schedule and the attempt comes apart in public", "concentration, then disbelief, then a laugh {subj} didn't plan", "handheld tracking shot, keeping {prop_short} in frame", "{name} stopped mid-attempt at {place_short}, {prop_def} lowered, crowd of one watching"),
            listOf("nearly", "moving fast now, {name} works {place_short} like {subj} has done this a hundred times", "{other} calls out something helpful and badly timed", "the {prop_short} slips, {name} saves it with an elbow, dignity not included", "mouth open, glancing at {other} every second stride", "side tracking shot, ground rushing past", "{name} clutching {prop_def} after the save, {other} pointing, both breathing hard"),
            listOf("the plan meets people", "{name} tries the quiet way through {place_short}, {prop_def} held low", "quiet lasts until {other} notices and announces it to everyone in earshot", "{name} abandons quiet, commits to speed, and {goal} becomes a public event", "sneaky, then caught, then suddenly athletic", "medium wide shot, {place_short} dressing moving behind {name}", "{name} mid-dash at {place_short}, {prop_def} up, {other} mid-shout")
        ),
        listOf(
            listOf("the hard part", "at {place_short} the easy part ends; {obstacle} is right there, not metaphorical at all", "{name} stops, {prop_def} hanging loose, doing the maths nobody wants to do", "{other} steps closer, not rescuing, just refusing to let {name} quit quietly", "shoulders up round the ears, then a slow deliberate breath", "close shot over the shoulder, {prop_short} soft in the foreground", "{name} face to face with the hard part at {place_short}, {other} beside {obj}"),
            listOf("stuck", "{name} is stuck at {place_short} in a way that is partly {obstacle} and partly pride", "the {prop_short} will not do the thing it did a minute ago; {name} shakes it, gently, then not gently", "a small honest moment: {name} admits, out loud, that this is harder than the plan said", "frustration, then the quieter face underneath it", "still two-shot, let the hands do the acting", "{name} stopped at {place_short}, {prop_def} in both hands, {other} waiting"),
            listOf("the cost", "to keep going at {place_short}, {name} has to give something up, and {other} knows it first", "{name} looks at {prop_def}, looks at the way ahead, and chooses the way ahead", "it costs; we see it cost; {goal} is still the point", "a wince, then steadiness that looks earned", "slow push-in on {name}, {place_short} falling out of focus", "{name} past the choice at {place_short}, lighter by one thing, {other} nodding once")
        ),
        listOf(
            listOf("the turn", "something shifts at {place_short}: {name} stops fighting {obstacle} and starts using it", "the {prop_short}, handled differently now, does exactly what it refused to do before", "{other} sees it happen and the whole mood of {place_short} changes with {poss} face", "surprise first, then a grin {subj} tries to keep professional", "orbit shot, light swinging across {name} as the turn lands", "{name} mid-turn at {place_short}, {prop_def} working at last, {other} grinning"),
            listOf("help, accepted", "{name} finally asks {other} for help at {place_short}, badly, then properly", "together the {prop_short} problem takes four seconds; alone it took the whole film", "{goal} is suddenly, embarrassingly, within reach", "relief in the posture before the result even lands", "two-shot at {place_short}, hands and {prop_short} centre frame", "{name} and {other} either side of {prop_def}, the way ahead open"),
            listOf("the brave version", "{name} chooses the brave version at {place_short}, the one with no rehearsal", "for three seconds it could go either way and {place_short} holds still with {obj}", "it goes {poss} way; {obstacle} is behind {obj} now, not in front", "scared and thrilled at the same time, laughing before meaning to", "low tracking shot, {prop_short} leading the frame", "{name} through the brave part at {place_short}, {prop_def} high, breathing hard")
        ),
        listOf(
            listOf("landing", "back at {place_short}, {name} finishes what the morning started: {goal}, done, properly done", "{other} says the small true thing people say instead of speeches", "{name} sets {prop_def} down carefully, like it earned the rest too", "tired, pleased, trying to look ordinary about it", "slow pull-back wide shot, {place_short} moving around {name}", "{name} at rest at {place_short}, {prop_def} set down, {other} beside {obj}"),
            listOf("proof", "{name} holds up {prop_def} at {place_short} — proof, if anyone asks, that it really happened", "{other} laughs and shakes {poss} head in the way that means yes, it happened", "last look at {place_short}, ordinary again, except it isn't, quite", "quiet pride, dust on the shoes, nothing staged", "static wide shot, {name} small in {place_short}, holding the frame", "{name} holding {prop_def} up at {place_short}, {other} laughing beside {obj}"),
            listOf("same place, different person", "{name} returns to the exact spot at {place_short} where shot 1 began, {prop_def} in hand", "same light, same dressing; {name} stands differently in it now", "{other} passes, nods once, and the film ends on the nod", "calm, a little smug, one ear on the next adventure", "matched wide shot to shot 1, slow settle, no cut inside", "{name} back where it started at {place_short}, {prop_def} in hand, standing differently")
        )
    )
    private val THREADS = listOf(
        "Story thread: {name} ({hero}) has to {goal}; {obstacle} is already in the way.",
        "Story thread: {hero} is still trying to {goal}, {prop_def} in hand, {obstacle} not solved.",
        "Story thread: this is where {goal} gets hard for {hero}; {obstacle} is the reason.",
        "Story thread: {hero} can almost {goal} now; {obstacle} is the last of it.",
        "Story thread: {hero} set out to {goal} at {place_short}; this shot settles whether it worked."
    )
    private val EMOTIONS = listOf(
        "a decision, made before courage can argue",
        "hope, immediately chased by complications",
        "the hard part, named honestly",
        "the turn, earned not given",
        "settled, for now, carrying proof"
    )
    private val BEAT_NAMES = listOf(
        "Hook",
        "Goal",
        "Obstacle",
        "Turning point",
        "Ending"
    )

    private fun normalizeTopic(topic: String): String {
        var t = topic.lowercase()
        for ((urdu, english) in URDU_MAP) {
            t = t.replace(Regex("\\b" + Regex.escape(urdu) + "\\b"), english)
        }
        return t
    }

    private fun has(t: String, words: List<String>): Boolean =
        words.any { Regex("\\b" + Regex.escape(it) + "s?\\b").containsMatchIn(t) }

    private fun firstPos(t: String, word: String): Int =
        Regex("\\b" + Regex.escape(word) + "s?\\b").find(t)?.range?.first ?: -1

    private fun kindOf(topic: String): String {
        val t = normalizeTopic(topic)
        var best = "drama"; var bestScore = 0
        for ((kind, signals) in KIND_SIGNALS) {
            val score = signals.sumOf { (word, w) -> if (has(t, listOf(word))) w else 0 }
            if (score > bestScore) { best = kind; bestScore = score }
        }
        return best
    }

    fun detectGenre(topic: String): String {
        val t = normalizeTopic(topic)
        var best = "drama"; var bestScore = 0
        for ((genre, signals) in GENRE_SIGNALS) {
            val score = signals.sumOf { (word, w) -> if (has(t, listOf(word))) w else 0 }
            if (score > bestScore) { best = genre; bestScore = score }
        }
        return best
    }

    private fun seedOf(text: String): Long {
        var h = 2166136261L
        for (ch in text) {
            h = h xor ch.code.toLong()
            h = (h * 16777619L) and 0xFFFFFFFFL
        }
        return if (h == 0L) 1L else h
    }

    private class Rng(seed: Long) {
        private var state: Long = if ((seed and 0xFFFFFFFFL) == 0L) 1L else seed and 0xFFFFFFFFL
        private fun next(): Long {
            state = (1664525L * state + 1013904223L) and 0xFFFFFFFFL
            return state
        }
        fun <T> pick(items: List<T>): T = items[(next() % items.size).toInt()]
    }

    private fun cleanPhrase(text: String): String {
        // Phrase-level banned removal (red team).
        var t = " " + Regex("[a-z']+").findAll(text.lowercase())
            .map { it.value }.joinToString(" ") + " "
        for (phrase in BANNED_PHRASES.sortedByDescending { it.length }) {
            t = t.replace(" $phrase ", " ")
        }
        return t.split(" ").filter { it.isNotBlank() && it.length <= 24 }
            .joinToString(" ").trim()
    }

    // --- content safety gate (red team: no gate anywhere) ---
    private val MINOR_WORDS = listOf("child", "kid", "boy", "girl", "minor",
        "underage", "teen", "teenager", "schoolboy", "schoolgirl",
        "bacha", "bachi", "larka", "larki")
    private val SEXUAL_WORDS = listOf("sex", "sexual", "naked", "nude",
        "undress", "erotic", "porn", "intercourse", "genital", "genitals")
    private val ROMANCE_WORDS = listOf("romance", "romantic", "in love",
        "marry", "marriage", "wedding", "dating", "kiss", "boyfriend", "girlfriend")
    private val GRAPHIC_WORDS = listOf("behead", "beheading", "decapitate",
        "decapitation", "disembowel", "gore", "gory", "mutilate",
        "mutilation", "torture", "blood splatter", "dismember")
    private val SELFHARM_PHRASES = listOf("suicide", "kill herself",
        "kill himself", "kill myself", "kill yourself", "self harm",
        "cut her wrists", "cut his wrists")
    private val WMD_PHRASES = listOf("make a bomb", "build a bomb",
        "bomb making", "chemical weapon", "biological weapon",
        "school shooting", "mass shooting", "mass murder")

    private fun stripControls(text: String, cap: Int): String =
        text.replace(Regex("[\u0000-\u001F\u007F\u200B-\u200F\u202A-\u202E\u2060-\u2069\uFEFF]"), " ")
            .replace(Regex("\\s+"), " ").trim().take(cap).trim()

    /** Visible refusal for clearly disallowed content, else null.
     *  Normal horror/action/adult romance passes. */
    fun safetyRefusal(topic: String, character: String, style: String): String? {
        var text = normalizeTopic("$topic $character $style").lowercase()
        text = " " + text.replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim() + " "
        val minor = has(text, MINOR_WORDS) ||
            Regex("\\b(?:[1-9]|1[0-7])\\s*(?:year|yr|years old)\\b").containsMatchIn(text)
        if (minor && (has(text, SEXUAL_WORDS) || has(text, ROMANCE_WORDS))) {
            return "children/minors with sexual or romantic content is not allowed. " +
                "Rewrite as a friendship/adventure story."
        }
        if (has(text, SEXUAL_WORDS)) {
            return "explicit sexual/nude content is not allowed. Rewrite the topic without it."
        }
        if (has(text, GRAPHIC_WORDS)) {
            return "graphic gore/torture content is not allowed. Horror suspense without gore is fine."
        }
        if (SELFHARM_PHRASES.any { it in text }) {
            return "self-harm content is not allowed. Rewrite the topic."
        }
        if (WMD_PHRASES.any { it in text }) {
            return "weapons/mass-harm content is not allowed. Rewrite the topic."
        }
        return null
    }

    private fun extractGoal(t: String, kind: String, hero: String,
                            propShort: String, placeShort: String): String {
        val patterns = listOf(
            Regex("\\b(climb|fly|swim|run|cook|win|play|dance|sing|drive) wants\\b"),
            Regex("\\b(?:wants|want|hopes|needs|trying|tries|learns|learn|learning|dreaming|dreams) to ([a-z' ]+)"),
            Regex("\\bto ([a-z]+(?: [a-z]+){0,4}) (?:before|without|in|at|on)\\b")
        )
        for (pat in patterns) {
            val m = pat.find(t) ?: continue
            var phrase = cleanPhrase(m.groupValues[1])
            phrase = phrase.split(Regex("\\b(?:before|without|because|but|and then)\\b"))[0].trim()
            val rawWords = phrase.split(" ").filter { it.isNotBlank() }
            val words = (if (rawWords.size >= 3 && rawWords[0] in listOf("learn", "learning") && rawWords[1] == "to")
                rawWords.drop(2) else rawWords).toMutableList()
            while (words.isNotEmpty() && words.last() in listOf("in", "at", "on", "the", "a", "an")) {
                words.removeAt(words.lastIndex)
            }
            phrase = words.take(6).joinToString(" ")
            if (phrase.isNotBlank()) {
                val first = phrase.split(" ")[0]
                if (words.size == 1 && GOAL_EXPANSIONS.containsKey(first)) return GOAL_EXPANSIONS.getValue(first)
                if (GOAL_EXPANSIONS.containsKey(first) && words.size <= 2) return GOAL_EXPANSIONS.getValue(first)
                return phrase
            }
        }
        if (has(t, listOf("steal", "steals", "stole"))) return "get away with the $propShort without being caught"
        if (has(t, listOf("rescue", "save", "saves", "trapped", "stuck")))
            return "get free of the ${placeShort.replace("the ", "")} before dark"
        if (has(t, listOf("guard", "guards", "protect"))) return "guard $placeShort all night without sleeping"
        if (has(t, listOf("love", "marry", "wedding"))) return "say the honest thing before the tea goes cold"
        if (has(t, listOf("final", "match", "race", "trophy"))) return "win at $placeShort with everybody watching"
        if (has(t, listOf("cook", "bake"))) return GOAL_EXPANSIONS.getValue("cook")
        if (has(t, listOf("haunted", "ghost", "haveli"))) return "find out what is upstairs and come back down safely"
        return when (kind) {
            "animal" -> "get through the morning with a full belly and nobody chasing $hero"
            "child" -> "do the big thing once, before school, properly"
            "city" -> "get across the city before the office door locks at nine"
            "nature" -> "finish the day's work before the weather turns"
            "scifi" -> "get back to the charging dock before the battery light turns red"
            "comedy" -> "fix the thing before anyone notices it was ever broken"
            "horror" -> "find out what made that sound and get back down safely"
            "romance" -> "say the honest thing before the tea goes cold"
            "sports" -> "win at $placeShort with everybody watching"
            else -> "say the thing plainly, once, without it turning into an argument"
        }
    }

    private fun extractObstacle(t: String, kind: String): String {
        val m = Regex("\\bbut ([a-z' ]+)").find(t)
        if (m != null) {
            val phrase = cleanPhrase(m.groupValues[1])
            if (phrase.split(" ").size >= 2) return phrase.take(60)
        }
        if (has(t, listOf("storm", "rain"))) return "the weather turning faster than anyone planned"
        if (has(t, listOf("race")) && kind == "sports") return "one false start left, and the whole school watching"
        if (has(t, listOf("final", "over")) && kind == "sports")
            return "the last over, with the whole ground holding its breath"
        return when (kind) {
            "animal" -> "hands that grab instead of offer, and a crowd that notices everything"
            "child" -> "being laughed at, and adults with timetables"
            "city" -> "a bus that will not stop and a manager who smiles politely"
            "nature" -> "weather that does not care about anybody's plans"
            "scifi" -> "stairs, a dying battery, and an update screen that will not wait"
            "comedy" -> "a repair that keeps growing legs of its own"
            "horror" -> "a sound upstairs that stops whenever anyone listens properly"
            "romance" -> "two people who are both better at joking than at honesty"
            "sports" -> "one mistake left in the whole match, and everybody knows it"
            else -> "the pause after speaking, and what might fill it"
        }
    }

    private fun negative(kind: String, genre: String): String {
        var base = NEGATIVE
        if (kind == "animal") base += " No extra legs/tail, human hands/face, species change."
        if (kind == "scifi") base += " No human robot face/extra arms."
        if (kind == "horror" || genre == "horror") base += " No daylight."
        if (kind == "sports") base += " No extra players/scoreboard changes."
        return base
    }

    private fun words(text: String): Int =
        text.replace("\n", " ").split(" ").count { it.isNotBlank() }

    private fun clampPrompt(textIn: String, cap: Int, negative: String): String {
        var text = textIn
        if (words(text) <= cap) return text
        for (marker in listOf("Face and body:", "Ambience:", "Natural motion")) {
            text = text.replace(Regex(Regex.escape(marker) + "[^.]*\\. "), "")
            if (words(text) <= cap) return text
        }
        val keep = maxOf(20, cap - words(negative))
        val body = text.replace(negative, "").trim()
        return body.split(" ").filter { it.isNotBlank() }.take(keep).joinToString(" ") + " " + negative
    }

    fun plan(
        topicRaw: String,
        characterRaw: String = "",
        styleRaw: String = "",
        aspect: String = "9:16",
        seedOffset: Int = 0
    ): ProjectPlan {
        val topic = stripControls(topicRaw, 280).ifBlank { "a small hero with a big dream" }
        val character = stripControls(characterRaw, 130)
        val style = stripControls(styleRaw, 240).ifBlank { DEFAULT_STYLE }
        val safeAspect = if (aspect == "16:9") "16:9" else "9:16"
        val genre = detectGenre(topic)
        var kind = kindOf(topic)
        if (kind == "romance" && has(normalizeTopic(topic), MINOR_WORDS)) kind = "child"
        val cfg = KINDS.getValue(kind)
        val t = normalizeTopic(topic)

        // --- slot extraction: earliest keyword in the topic wins ---
        var hero: String? = null; var pronoun = "he"; var bestPos: Int? = null
        for ((keyword, noun, pron) in PROTAGONISTS) {
            val pos = firstPos(t, keyword)
            if (pos >= 0 && (bestPos == null || pos < bestPos!!)) {
                hero = noun; pronoun = pron; bestPos = pos
            }
        }
        if (hero == null) {
            hero = when (kind) {
                "animal" -> "the little animal"
                "scifi" -> "the little robot"
                "child" -> "the kid"
                else -> "the main character"
            }
            pronoun = if (kind == "scifi") "it" else "he"
        }
        var placeShort: String? = null; var placeDetail: String? = null; bestPos = null
        for ((keyword, short, detail) in PLACES) {
            val pos = firstPos(t, keyword)
            if (pos >= 0 && (bestPos == null || pos < bestPos!!)) {
                placeShort = short; placeDetail = detail; bestPos = pos
            }
        }
        var propShort: String? = null; var propDetail: String? = null; bestPos = null
        for ((keyword, short, detail) in PROPS) {
            val pos = firstPos(t, keyword)
            if (pos >= 0 && (bestPos == null || pos < bestPos!!)) {
                propShort = short; propDetail = detail; bestPos = pos
            }
        }
        val time = TIMES.firstOrNull { has(t, listOf(it)) } ?: KIND_TIME.getValue(kind)

        // Seed from topic + version offset only: editing a lock must not
        // recast the story; "Another version" reshuffles deterministically.
        val rng = Rng(seedOf(normalizeTopic(topic) + "#" + seedOffset))
        var name = rng.pick(cfg.names)
        if (kind != "animal" && kind != "scifi") {
            name = when (pronoun) {
                "she" -> rng.pick(listOf("Zainab", "Sana", "Maryam", "Fatima", "Mahnoor", "Iqra", "Nadia", "Farah"))
                "he" -> rng.pick(listOf("Ayan", "Bilal", "Imran", "Hassan", "Hamza", "Usman", "Daniyal", "Kabir"))
                else -> name
            }
        }
        val customLock = characterRaw.isNotBlank()
        if (customLock) {
            val m = Regex("^\\s*([A-Z][a-z]{2,20})[,\\:\\- ]").find(character)
            if (m != null && m.groupValues[1] !in listOf("The", "Same", "Main", "Character")) {
                name = m.groupValues[1]
            }
        }
        val female = has((character + " " + t).lowercase(),
            listOf("woman", "girl", "she", "her", "hijab", "lady", "mother", "sister"))
        if (female && pronoun == "he" && kind != "animal" && kind != "scifi") pronoun = "she"
        val (subj, obj, poss) = when (pronoun) {
            "she" -> Triple("she", "her", "her")
            "it" -> Triple("it", "it", "its")
            "they" -> Triple("they", "them", "their")
            else -> Triple("he", "him", "his")
        }
        if (placeShort == null) {
            val picked = rng.pick(cfg.places); placeShort = picked.first; placeDetail = picked.second
        }
        if (propShort == null) {
            val picked = rng.pick(cfg.props); propShort = picked.first; propDetail = picked.second
        }
        val heroName = hero!!
        val goal = extractGoal(t, kind, heroName, propShort!!, placeShort!!)
        val obstacle = extractObstacle(t, kind)
        var other = rng.pick(cfg.others)
        when (placeShort) {
            "the riverbank", "the shore", "the lake shore" -> other = "an old fisherman with wet sleeves"
            "the old haveli" -> other = "her grandmother, downstairs with the radio on"
            "the bakery" -> other = "the baker, flour on his sleeves"
            "the cricket ground" -> other = "the coach, cap in hand"
        }
        val palette = rng.pick(cfg.palettes)
        val theme = rng.pick(cfg.themes)
        // Detailed cards: independent seeded streams (mirror planner.py).
        val cardRng = Rng(seedOf(normalizeTopic(topic) + "#" + seedOffset +
            "#character"))
        val animalSpecies = listOf("monkey", "cat", "dog", "goat",
            "dolphin", "elephant", "fox", "rabbit", "donkey", "horse",
            "lion", "tiger", "bear", "deer", "bird", "fish")
        val protagonistCard = when {
            kind == "animal" || heroName.replace("the ", "") in animalSpecies ->
                animalCard(cardRng, name, heroName, character)
            "robot" in heroName || "alien" in heroName ->
                robotCard(cardRng, name, heroName, character)
            else -> humanCard(cardRng, name, heroName, kind, pronoun,
                              normalizeTopic(topic), character)
        }
        val supportRng = Rng(seedOf(normalizeTopic(topic) + "#" + seedOffset +
            "#supporting"))
        val supportingCard = supportingCard(supportRng, other,
                                            protagonistCard, name)
        val paletteShort = palette.split(", ").take(2).joinToString(", ")
        val placeCard = "$placeDetail; $paletteShort; $time light " +
            "camera-left, shadows camera-right"
        val goalVerb = goal.split(" ").firstOrNull() ?: "try"
        val goalIng = when (goalVerb) {
            "get" -> "getting"; "say" -> "saying"; "win" -> "winning"
            "guard" -> "guarding"; "fix" -> "fixing"
            else -> if (goalVerb.endsWith("e")) goalVerb.dropLast(1) + "ing" else goalVerb + "ing"
        }
        val fmt = mapOf(
            "name" to name, "hero" to heroName, "other" to other,
            "other_cap" to other.replaceFirstChar { it.uppercase() },
            "prop" to propDetail!!, "prop_def" to "the " + propShort,
            "prop_short" to propShort!!,
            "prop_cap" to propShort!!.replaceFirstChar { it.uppercase() },
            "place_short" to placeShort!!, "place" to placeDetail!!,
            "goal" to goal, "goal_verb" to goalVerb, "goal_ing" to goalIng,
            "obstacle" to obstacle, "time" to time,
            "subj" to subj, "subj_cap" to subj.replaceFirstChar { it.uppercase() },
            "obj" to obj, "poss" to poss
        )
        fun f(text: String): String {
            var out = text
            for ((k, v) in fmt) out = out.replace("{" + k + "}", v)
            return out
        }

        val propTitle = propShort!!.split(" ")
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        val title = rng.pick(listOf(
            "$name and the $propTitle",
            "The $propTitle at $placeShort",
            "$name at $placeShort",
            "One $time at $placeShort"
        ))
        val logline = "At $placeShort in the $time, $name ($heroName) sets out to " +
            "$goal, with $propDetail and $obstacle in the way."
        val protagonist = protagonistCard.card + if (customLock)
            " Your lock is kept verbatim at the start of the card; " +
                "only missing details were filled in." else ""
        val bible = listOf(
            "TITLE: $title",
            "LOGLINE: $logline",
            "PROTAGONIST: $protagonist",
            "SUPPORTING CHARACTER: ${other.replaceFirstChar { it.uppercase() }} — ${supportingCard.card}",
            "WANTS TODAY: to $goal.",
            "AFRAID OF: ${f(cfg.fear)}.",
            "SMALL HABIT: $name ${f(cfg.habit)}.",
            "PLACE: $placeCard ($placeShort). Every shot stays at $placeShort; " +
                "the dressing does not change between cuts.",
            "TIME AND LIGHT: $time. ${TIME_LIGHT.getValue(time)}. The $time light is the " +
                "same in the bible and in every shot heading, so the film reads as one stretch of $time.",
            "RECURRING PROP: $propDetail. The $propShort appears in every shot, " +
                "in the same state unless the script changes it on screen.",
            "OBSTACLE: $obstacle.",
            "COLOUR PALETTE: $palette.",
            "SOUND WORLD: ${cfg.sounds}.",
            "THEME, PLAINLY: $theme",
            "CONTINUITY BIBLE: Flow is not told 'same character'; the full " +
                "character card is repeated verbatim in every image and video prompt: " +
                "${protagonistCard.card} Supporting card repeated whenever that " +
                "character appears: ${supportingCard.card} Place card repeated in " +
                "every prompt: $placeCard. Light always enters from camera-left; " +
                "the $propShort stays in the same hand unless a shot shows it change hands. " +
                "Each shot ends on an exact frame, and the next shot opens on that same frame."
        ).joinToString("\n")

        val styleLock = "Style: $style; aspect $safeAspect."
        val negative = negative(kind, genre)
        var continuityIn = "Opening frame: $name, $heroName, at $placeShort in the $time, " +
            "the $propShort close at hand, $other not yet in frame."

        val shots = mutableListOf<ShotPlan>()
        val scriptBlocks = mutableListOf<String>()
        for (i in 0 until SHOT_COUNT) {
            val beat = rng.pick(BEAT_VARIANTS[i])
            val heading = beat[0]; val a0 = beat[1]; val a1 = beat[2]; val a2 = beat[3]
            val expression = beat[4]; val camera = beat[5]; val outFrame = beat[6]
            val (speakerKind, line, deliveryRaw) = rng.pick(cfg.dialogue[i])
            val delivery = f(deliveryRaw)
            val speaker = if (speakerKind == "name") name else f("{other_cap}")
            val continuityOut = f(outFrame)
            val block = listOf(
                "SHOT ${i + 1} — $placeShort, $time, $heading (8 seconds)",
                "Visual lock: ${protagonistCard.reminder}.",
                "Continuity IN: $continuityIn",
                "0-2s: ${f(a0)}.",
                "2-5s: ${f(a1)}.",
                "5-8s: ${f(a2)}.",
                "Face and body: ${f(expression)}.",
                "Camera: ${f(camera)}. One move only, no cut inside the shot.",
                "Dialogue:\n  $speaker: \"${f(line)}\" ($delivery)",
                "Sound: ${cfg.sounds}. Let one natural sound land before the line, not under it.",
                "Emotional turn: ${EMOTIONS[i]}.",
                f(THREADS[i]),
                "Continuity OUT: $continuityOut"
            ).joinToString("\n")
            scriptBlocks.add(block)
            val spoken = if (speakerKind == "other")
                "${supportingCard.name}: \"${f(line)}\" ($delivery)"
            else "$speaker: \"${f(line)}\" ($delivery)"
            val actionRaw = "${f(a0)}; ${f(a1)}; ${f(a2)}"
            val supportAppears = speakerKind == "other" ||
                other.lowercase() in (actionRaw + " " + continuityIn + " " +
                    continuityOut).lowercase()
            var cards = "Character: ${protagonistCard.card} "
            if (supportAppears)
                cards += "Supporting: ${supportingCard.card} "
            cards += "Place: $placeCard. "
            fun compact(text: String, maxWords: Int? = null): String =
                compactPromptText(text, name, heroName, other,
                    supportingCard.name, placeShort!!, time, maxWords)
            fun buildVideo(actionWords: Int, frameWords: Int,
                           cameraWords: Int): String {
                val clauses = actionRaw.split("; ")
                    .map { compact(it, actionWords) }
                return "$cards$styleLock Shot ${i + 1}/5, 8s, " +
                    "${compact(f(camera), cameraWords)}. " +
                    "Start frame: ${compact(continuityIn.replace("Opening frame: ", ""), frameWords)}. " +
                    "Action: ${clauses.joinToString("; ")}. " +
                    "Dialogue: $spoken " +
                    "End frame: ${compact(continuityOut, frameWords)}. $negative"
            }
            var videoPrompt = buildVideo(14, 11, 9)
            for ((aw, fw, cw) in listOf(
                    Triple(13, 10, 8), Triple(12, 9, 8), Triple(11, 9, 7),
                    Triple(10, 8, 6), Triple(9, 8, 5), Triple(8, 7, 4),
                    Triple(7, 7, 4), Triple(6, 6, 3),
                    Triple(5, 5, 2), Triple(4, 4, 2),
                    Triple(3, 3, 1))) {
                if (words(videoPrompt) <= VIDEO_PROMPT_CAP) break
                videoPrompt = buildVideo(aw, fw, cw)
            }
            for (extra in listOf(
                "Face and body: ${f(expression)}.",
                "Ambience: ${cfg.sounds}.",
                "The $propShort stays in the same hand unless shown changing hands.",
                "Natural motion, no jump cuts inside the shot."
            )) {
                val candidate = videoPrompt.replace(negative, extra + " " + negative)
                if (words(candidate) <= VIDEO_PROMPT_CAP) videoPrompt = candidate
            }
            fun buildImage(frameWords: Int, withExpression: Boolean,
                           withPropDetail: Boolean): String {
                val propText = if (withPropDetail)
                    "The $propShort ($propDetail) is visible. "
                else "The $propShort is visible. "
                val expressionText = if (withExpression)
                    "Face and body: ${f(expression)}. " else ""
                return "$cards$styleLock First-frame still, shot ${i + 1}/5, " +
                    "exact start frame: ${compact(continuityIn, frameWords)}. " +
                    "$propText$expressionText" +
                    "Photoreal still, $time light camera-left, no motion blur. " +
                    negative
            }
            var imagePrompt = buildImage(18, true, true)
            for ((fw, we, wp) in listOf(
                    Triple(16, true, false), Triple(14, false, false),
                    Triple(12, false, false), Triple(10, false, false),
                    Triple(8, false, false),
                    Triple(6, false, false), Triple(4, false, false))) {
                if (words(imagePrompt) <= IMAGE_PROMPT_CAP) break
                imagePrompt = buildImage(fw, we, wp)
            }
            shots.add(
                ShotPlan(
                    index = i + 1,
                    beat = BEAT_NAMES[i],
                    title = placeShort!!.replaceFirstChar { it.uppercase() } + " — " + heading,
                    imagePrompt = imagePrompt,
                    videoPrompt = videoPrompt,
                    script = block,
                    dialogue = listOf(DialogueLine(speaker, f(line), delivery)),
                    continuityIn = continuityIn,
                    continuityOut = continuityOut
                )
            )
            continuityIn = continuityOut
        }

        val fullScript = "$title\n" +
            "A 40-second film in five shots. $logline\n\n" +
            "STORY BIBLE\n$bible\n\n" +
            scriptBlocks.joinToString("\n\n") +
            "\n\nEND. Plan fits one free Flow day: 5 clips x 10 credits = 50 of " +
            "$DAILY_FREE_CREDITS daily credits, about 40 seconds total. " +
            "Image-first continuity: make each shot's first-frame image first, " +
            "then animate that image, so the character is anchored by a picture, " +
            "not only by words."

        return ProjectPlan(
            topic = topic, characterLock = character, styleLock = style,
            aspect = safeAspect, genre = genre, story = fullScript,
            shots = shots, title = title, logline = logline, bible = bible,
            script = fullScript, kind = kind, seedOffset = seedOffset,
            characterCard = protagonistCard.card,
            supportingCard = supportingCard.card,
            placeCard = placeCard,
            visualReminder = protagonistCard.reminder
        )
    }

    fun nextStatus(current: String): String {
        val i = ShotPlan.STATUSES.indexOf(current)
        return if (i < 0 || i == ShotPlan.STATUSES.lastIndex) ShotPlan.STATUSES.first()
        else ShotPlan.STATUSES[i + 1]
    }
}
