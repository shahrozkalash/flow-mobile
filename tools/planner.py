"""Python mirror of Planner.kt: slot-driven human-feeling script engine.

v0.4.0 fix for the deep-audit finding "7 fixed stories, topic mostly
discarded": the topic is parsed into slots (protagonist, goal, obstacle,
place, prop, time, kind) and those slots drive the bible AND every
shot's action, dialogue and prompts. Each kind (animal, child, city,
nature, scifi, comedy, drama, horror, romance, sports) has dialogue
variants per shot position; beat variants are seeded, and seed_offset
("Another version") reshuffles them deterministically. The bible is
derived from the same slots the beats use, so place/time/prop cannot
contradict the shots. Offline, no network, no AI model, clean-room.
Keep in lock-step with Planner.kt; test_planner.py drift-guards the
shared tables.
"""

import re as _re

DAILY_FREE_CREDITS = 50
SHOT_COUNT = 5
CREDITS_PER_CLIP = 10
SECONDS_PER_CLIP = 8
DEFAULT_CHARACTER = "the same main character in every shot, same face, same clothes, same hairstyle"
DEFAULT_STYLE = "cinematic, warm natural light, realistic, consistent colour grade"
NEGATIVE = "Avoid: changing face, changing clothes, extra fingers, distorted hands, text, watermark, logo."
STATUSES = ["planned", "copied", "generated", "downloaded", "failed"]

BANNED_PHRASES = [
    "delve", "tapestry", "vibrant", "journey", "unleash", "elevate",
    "realm", "in a world where", "little did he know", "little did she know",
    "heart pounding", "eyes widened", "a sense of", "testament to",
    "embark", "whispers of", "golden hues", "breathtaking", "mesmerizing",
    "captivating", "furthermore", "moreover", "ultimately", "in conclusion",
    "nestled", "bustling", "enchanting", "magical", "whimsical", "radiant",
    "serene", "tranquil", "picturesque", "awe-inspiring", "unforgettable",
    "everlasting", "boundless", "limitless", "dreams come true",
    "follow your dreams", "never give up", "believe in yourself",
    "against all odds", "once upon a time", "happily ever after",
    "the air was filled", "filled with wonder", "sparkled with",
    "danced in the light", "a symphony of", "kaleidoscope",
]

# Roman-Urdu topic words mapped to English before slot extraction, so
# "ek larka jo pahar par chadhna chahta hai" parses as a boy who wants
# to climb a mountain.
_URDU_MAP = {
    "larka": "boy", "larki": "girl", "bacha": "child", "bachi": "girl",
    "pahar": "mountain", "paharon": "mountain", "pahari": "mountain",
    "chadhna": "climb", "charhna": "climb", "urhna": "fly", "urna": "fly",
    "udna": "fly", "billi": "cat", "bandar": "monkey", "gaon": "village",
    "mohabbat": "love", "pyar": "love", "bhoot": "ghost", "kutta": "dog",
    "bakri": "goat", "sheher": "city", "chor": "steal", "raat": "night",
    "darya": "river", "samandar": "sea", "jangal": "forest",
    "khet": "field", "barish": "rain", "machli": "fish",
    "chahta": "wants", "chahti": "wants", "khelna": "play",
    "jeetna": "win", "bhagna": "run", "tairna": "swim",
    "khana": "cook", "pakana": "cook", "ghar": "house",
    "dost": "friend", "amma": "mother", "abu": "father",
    "subah": "morning", "shaam": "evening",
}


def _normalize_topic(topic):
    t = topic.lower()
    for urdu, english in _URDU_MAP.items():
        t = _re.sub(r"\b" + urdu + r"\b", english, t)
    return t


def _has(t, words):
    # Word-boundary matching: "driver" must not match "river",
    # "caterpillar" must not match "cat". Optional plural s.
    for w in words:
        if _re.search(r"\b" + _re.escape(w) + r"s?\b", t):
            return True
    return False


def _first_pos(t, word):
    m = _re.search(r"\b" + _re.escape(word) + r"s?\b", t)
    return m.start() if m else -1


# --- kind scoring: weighted, word-boundary, multi-signal -----------------
_KIND_SIGNALS = [
    ("horror", [("haunted", 3), ("ghost", 3), ("haveli", 3), ("horror", 3),
                ("scary", 2), ("bhoot", 3), ("dark", 1), ("night", 1),
                ("upstairs", 1), ("whisper", 1)]),
    ("romance", [("love", 3), ("wedding", 3), ("romance", 3),
                 ("strangers", 2), ("stranger", 1), ("heart", 1),
                 ("marry", 2), ("date", 1)]),
    ("sports", [("cricket", 3), ("football", 3), ("batsman", 3),
                ("race", 3), ("match", 2), ("trophy", 2), ("goal", 1),
                ("final", 1), ("win", 1), ("player", 2), ("runner", 2),
                ("stadium", 2), ("over", 1)]),
    ("scifi", [("robot", 3), ("alien", 3), ("space", 3), ("planet", 2),
               ("machine", 2), ("future", 1), ("rocket", 2)]),
    ("animal", [("monkey", 3), ("cat", 3), ("dog", 3), ("goat", 3),
                ("dolphin", 3), ("elephant", 3), ("fox", 3), ("rabbit", 3),
                ("donkey", 3), ("horse", 3), ("lion", 3), ("tiger", 3),
                ("bear", 3), ("deer", 3), ("bird", 2), ("fish", 2),
                ("animal", 2)]),
    ("child", [("boy", 2), ("girl", 2), ("child", 2), ("kid", 2),
               ("school", 2), ("kite", 2), ("fly", 1), ("climb", 1)]),
    ("comedy", [("funny", 3), ("comedy", 3), ("chair", 1), ("fix", 1),
                ("tape", 1), ("clown", 2)]),
    ("city", [("bus", 2), ("driver", 2), ("office", 2), ("traffic", 2),
              ("station", 2), ("city", 2), ("late", 1), ("train", 1)]),
    ("nature", [("river", 2), ("forest", 2), ("sea", 2), ("farm", 2),
                ("fisherman", 2), ("storm", 1), ("mountain", 1),
                ("village", 1), ("field", 1), ("rain", 1), ("swim", 2), ("lake", 2)]),
]
KIND_ORDER = [k for k, _ in _KIND_SIGNALS] + ["drama"]


def _kind(topic):
    t = _normalize_topic(topic)
    best, best_score = "drama", 0
    for kind, signals in _KIND_SIGNALS:
        score = sum(w for word, w in signals if _has(t, [word]))
        if score > best_score:
            best, best_score = kind, score
    return best


_GENRE_SIGNALS = [
    ("sci-fi", [("robot", 3), ("space", 3), ("alien", 3), ("planet", 2)]),
    ("horror", [("haunted", 3), ("ghost", 3), ("haveli", 3), ("horror", 3),
                ("scary", 2), ("dark", 1)]),
    ("sports", [("cricket", 3), ("football", 3), ("race", 3), ("match", 2),
                ("batsman", 3)]),
    ("romance", [("love", 3), ("wedding", 3), ("strangers", 2), ("romance", 3)]),
    ("comedy", [("funny", 3), ("comedy", 3), ("monkey", 2), ("cat", 1),
                ("goat", 1)]),
    ("adventure", [("mountain", 2), ("river", 2), ("village", 1),
                   ("travel", 2), ("climb", 1), ("fly", 1), ("sea", 1)]),
]


def detect_genre(topic):
    t = _normalize_topic(topic)
    best, best_score = "drama", 0
    for genre, signals in _GENRE_SIGNALS:
        score = sum(w for word, w in signals if _has(t, [word]))
        if score > best_score:
            best, best_score = genre, score
    return best


def _seed(text):
    h = 2166136261
    for ch in text:
        h ^= ord(ch)
        h = (h * 16777619) & 0xFFFFFFFF
    return h or 1


class _Rng:
    def __init__(self, seed):
        self.state = seed & 0xFFFFFFFF or 1

    def next(self):
        self.state = (1664525 * self.state + 1013904223) & 0xFFFFFFFF
        return self.state

    def pick(self, items):
        return items[self.next() % len(items)]


# --- slot lexicons --------------------------------------------------------
# protagonist keyword -> (hero noun phrase, pronoun set: he/she/it/they)
_PROTAGONISTS = [
    ("old man", "the old man", "he"), ("old woman", "the old woman", "she"),
    ("grandmother", "the grandmother", "she"),
    ("grandfather", "the grandfather", "he"),
    ("monkey", "the monkey", "he"), ("cat", "the cat", "she"),
    ("dog", "the dog", "he"), ("goat", "the goat", "she"),
    ("dolphin", "the dolphin", "she"), ("elephant", "the elephant", "he"),
    ("fox", "the fox", "he"), ("rabbit", "the rabbit", "she"),
    ("donkey", "the donkey", "he"), ("horse", "the horse", "he"),
    ("lion", "the lion", "he"), ("tiger", "the tiger", "he"),
    ("bear", "the bear", "he"), ("deer", "the deer", "she"),
    ("bird", "the bird", "she"), ("fish", "the fish", "she"),
    ("robot", "the little robot", "it"), ("alien", "the alien", "it"),
    ("batsman", "the young batsman", "he"), ("cricketer", "the cricketer", "he"),
    ("runner", "the runner", "she"), ("player", "the player", "he"),
    ("cook", "the cook", "he"), ("chef", "the chef", "she"),
    ("driver", "the bus driver", "he"), ("fisherman", "the fisherman", "he"),
    ("farmer", "the farmer", "he"), ("teacher", "the teacher", "she"),
    ("dancer", "the dancer", "she"), ("singer", "the singer", "she"),
    ("king", "the king", "he"), ("queen", "the queen", "she"),
    ("prince", "the prince", "he"), ("princess", "the princess", "she"),
    ("witch", "the witch", "she"), ("wizard", "the wizard", "he"),
    ("strangers", "one of the two strangers", "he"),
    ("stranger", "the stranger", "he"),
    ("boy", "the boy", "he"), ("girl", "the girl", "she"),
    ("child", "the child", "they"), ("kid", "the kid", "they"),
    ("woman", "the woman", "she"), ("man", "the man", "he"),
    ("mother", "the mother", "she"), ("father", "the father", "he"),
    ("sister", "the sister", "she"), ("brother", "the brother", "he"),
    ("friend", "the friend", "they"),
]

# place keyword -> (place_short, place_detail)
_PLACES = [
    ("haveli", "the old haveli",
     "an old haveli with a cracked courtyard, one staircase nobody uses, and doors that swell shut in the damp"),
    ("market", "the market",
     "a crowded market, crates stacked three high, a tea stall at the corner with a dented kettle"),
    ("bazaar", "the bazaar",
     "a narrow bazaar lane, sacks of lentils open to the air, one ceiling fan turning too slowly"),
    ("bakery", "the bakery",
     "a small bakery before opening, flour on the step, trays cooling by the shutter"),
    ("tea stall", "the tea stall",
     "a tea stall with four plastic stools, a kettle that never quite stops steaming"),
    ("cricket", "the cricket ground",
     "a dusty cricket ground, rope boundary sagging, one sightscreen with a torn corner"),
    ("stadium", "the stadium",
     "a small stadium, concrete steps, flags tied to the railing with string"),
    ("cook", "the kitchen",
     "a small kitchen, two chairs, one window over the sink, a clock that ticks too loud"),
    ("kitchen", "the kitchen",
     "a small kitchen, two chairs, one window over the sink, a clock that ticks too loud"),
    ("mountain", "the mountain path",
     "a stone path above a mountain village, one bent pine, washing lines below"),
    ("village", "the village",
     "a village lane at first light, smoke coming straight up from three chimneys"),
    ("river", "the riverbank",
     "a riverbank with flat stones, a rope tied to a stump, nets drying on a fence"),
    ("sea", "the shore",
     "a grey shore, boats pulled up on the sand, gulls arguing over nothing"),
    ("ocean", "the shore",
     "a grey shore, boats pulled up on the sand, gulls arguing over nothing"),
    ("forest", "the forest edge",
     "a forest edge, cut logs stacked badly, a thermos left on a stump"),
    ("school race", "the school track",
     "a school running track, chalk lines half washed away, one broken hurdle"),
    ("race", "the school track",
     "a school running track, chalk lines half washed away, one broken hurdle"),
    ("school", "the school gate",
     "a school gate with peeling paint, a bell somewhere inside, dust on the step"),
    ("station", "the station platform",
     "a railway platform, tea steam, a man asleep on his own bag"),
    ("bus", "the bus stop",
     "a bus stop outside a shuttered pharmacy, a puddle from last night's rain"),
    ("office", "the office gate",
     "an office gate with a guard's plastic chair, scooters parked in a crooked row"),
    ("city", "the city street",
     "a city street with a broken signal, rickshaws arguing in short horn bursts"),
    ("rooftop", "the rooftop",
     "a flat rooftop, a water tank, pigeons, the whole street below in shadow"),
    ("farm", "the farm",
     "a small farm, mud to the ankle after rain, one crow watching everything"),
    ("field", "the field",
     "a terraced field, wet earth, a scarecrow wearing somebody's old shirt"),
    ("desert", "the desert track",
     "a desert track, one thorn tree, heat coming off the stones"),
    ("island", "the island jetty",
     "a small island jetty, crates of fish, a boat knocking against the posts"),
    ("cave", "the cave mouth",
     "a cave mouth in the hillside, cool air breathing out of it, loose stones at the lip"),
    ("palace", "the palace steps",
     "palace steps worn smooth in the middle, guards pretending not to be bored"),
    ("planet", "the strange planet",
     "a strange planet, red dust, rocks like broken teeth, two moons too close together"),
    ("space", "the space station",
     "a cramped space station, cables taped to the wall, one window full of stars"),
    ("hospital", "the hospital corridor",
     "a hospital corridor, a trolley with one squeaky wheel, relatives asleep on benches"),
    ("bridge", "the bridge",
     "an old bridge, planks that give a little, the river loud underneath"),
    ("lake", "the lake shore",
     "a lake shore, reeds, a boat upside down on the grass"),
    ("house", "the house",
     "a small house, two rooms, a veranda with a ceiling fan and a plate of biscuits nobody is eating"),
    ("home", "the house",
     "a small house, two rooms, a veranda with a ceiling fan and a plate of biscuits nobody is eating"),
    ("street", "the street",
     "a quiet street outside a closed shop, one streetlight buzzing"),
    ("garden", "the garden",
     "a walled garden, a tap that drips, marigolds in paint tins"),
]

# prop trigger keyword -> (prop_short, prop_detail)
_PROPS = [
    ("phone", "phone", "a cracked blue phone with a cartoon sticker on the back"),
    ("cricket", "cricket bat", "a cricket bat with tape round the toe and a grip worn smooth"),
    ("bat", "cricket bat", "a cricket bat with tape round the toe and a grip worn smooth"),
    ("ball", "ball", "a scuffed tennis ball, half its felt gone"),
    ("trophy", "trophy", "a small trophy with one handle bent"),
    ("fly", "paper plane", "a paper plane folded from a maths worksheet, one wing bent"),
    ("race", "running shoes", "running shoes with one lace shorter than the other"),
    ("bakery", "bread tray", "a tray of bread rolls, one already missing"),
    ("plane", "paper plane", "a paper plane folded from a maths worksheet, one wing bent"),
    ("kite", "kite", "a kite made from a shopping bag and two thin sticks"),
    ("climb", "rope", "a coil of rope with three knots in the wrong places"),
    ("rescue", "rope", "a wet rope with a frayed end, smelling of river water"),
    ("net", "net", "a fishing net with a hole mended in red thread"),
    ("cook", "steel pot", "a dented steel pot with a lid that rattles"),
    ("kitchen", "steel pot", "a dented steel pot with a lid that rattles"),
    ("key", "key", "a house key on a blue string"),
    ("lamp", "lamp", "a brass lamp with a cracked glass shade"),
    ("torch", "torch", "a torch that works only if you shake it"),
    ("cup", "cup", "a chipped enamel cup nobody will throw away"),
    ("chair", "chair", "a plastic chair with one cracked leg"),
    ("umbrella", "umbrella", "an umbrella with one rib bent the wrong way"),
    ("bicycle", "bicycle", "a bicycle with a bell that rings by itself on bumps"),
    ("boat", "boat", "a wooden boat with paint peeling off the bow"),
    ("book", "book", "a book with soft corners and a bus ticket for a bookmark"),
    ("letter", "letter", "a folded letter with soft corners"),
    ("ring", "ring", "a plain ring kept in a matchbox"),
    ("cake", "cake", "a small cake in a tin, icing slightly lopsided"),
    ("bread", "bread tray", "a tray of bread rolls, one already missing"),
    ("camera", "camera", "an old camera with a strap held by a safety pin"),
    ("guitar", "guitar", "a guitar with one string newer than the rest"),
    ("sword", "sword", "a blunt practice sword with a taped grip"),
    ("bag", "bag", "a school bag with one strap repaired in green thread"),
    ("map", "map", "a hand-drawn map, wrong in two places"),
    ("clock", "clock", "a wall clock that ticks too loud"),
    ("mirror", "mirror", "a mirror with a crack in one corner"),
    ("doll", "doll", "a cloth doll with one button eye"),
    ("seed", "seedling", "a seedling in a cut plastic bottle"),
    ("plant", "seedling", "a seedling in a cut plastic bottle"),
    ("egg", "egg", "a single egg carried in a handkerchief"),
    ("basket", "basket", "a basket with a handle wrapped in cloth"),
    ("bucket", "bucket", "a wooden bucket that leaks from one corner"),
    ("scarf", "scarf", "a red scarf with a loose thread at the end"),
    ("shoes", "shoes", "scuffed shoes, one lace shorter than the other"),
    ("tape", "tape", "a roll of silver tape, nearly finished"),
]

_TIMES = ["midnight", "night", "dawn", "morning", "afternoon", "evening",
          "sunset", "dusk"]
_KIND_TIME = {
    "horror": "night", "romance": "evening", "sports": "afternoon",
    "animal": "morning", "child": "morning", "city": "morning",
    "nature": "morning", "scifi": "evening", "comedy": "morning",
    "drama": "evening",
}
_TIME_LIGHT = {
    "midnight": "one bulb and a lot of dark; light comes from a single side and stays there",
    "night": "streetlight and window light only, same side in every shot so cuts match",
    "dawn": "thin first light, long shadows, the sky pale before it turns blue",
    "morning": "flat early light in shot 1, harder by shot 3, same direction throughout",
    "afternoon": "hard afternoon light, short shadows, dust visible in it",
    "evening": "light going thin and warm, longer shadows each shot, same side throughout",
    "sunset": "low orange light dropping a little more each shot, same side throughout",
    "dusk": "blue-grey dusk, windows starting to light up behind the action",
}

_GOAL_EXPANSIONS = {
    "cook": "cook a proper meal without burning it",
    "fly": "fly, just once, before school and sensible adults",
    "climb": "climb to the top of the mountain path before the light goes",
    "swim": "swim across without stopping or panicking",
    "win": "win, properly, with everybody watching",
    "run": "run the whole way without stopping",
    "dance": "dance in front of people without freezing",
    "sing": "sing the whole song without the voice cracking",
    "drive": "drive across the city without one mistake",
    "play": "play properly, not just make up the numbers",
}

_STOPWORDS = set(
    "a an the who whom whose which what when where why how is are was were "
    "be been being in on at of to for with without and or but if then so "
    "very really just one two his her its their he she it they him them "
    "jo hai hain ek par mein se ka ki ke aur bhi nahi".split())


def _clean_phrase(text):
    # Phrase-level banned removal (red team: word filter never removed
    # multi-word phrases like "heart pounding").
    t = " " + " ".join(_re.findall(r"[a-z']+", text.lower())) + " "
    for phrase in sorted(BANNED_PHRASES, key=len, reverse=True):
        t = t.replace(" " + phrase + " ", " ")
    words = [w for w in t.split() if len(w) <= 24]
    return " ".join(words).strip()


# --- content safety gate (red team: no gate anywhere) -------------------
_MINOR_WORDS = ["child", "kid", "boy", "girl", "minor", "underage", "teen",
                "teenager", "schoolboy", "schoolgirl", "bacha", "bachi",
                "larka", "larki"]
_SEXUAL_WORDS = ["sex", "sexual", "naked", "nude", "undress", "erotic",
                 "porn", "intercourse", "genital", "genitals"]
_ROMANCE_WORDS = ["romance", "romantic", "in love", "marry", "marriage",
                  "wedding", "dating", "kiss", "boyfriend", "girlfriend"]
_GRAPHIC_WORDS = ["behead", "beheading", "decapitate", "decapitation",
                  "disembowel", "gore", "gory", "mutilate", "mutilation",
                  "torture", "blood splatter", "dismember"]
_SELFHARM_PHRASES = ["suicide", "kill herself", "kill himself",
                     "kill myself", "kill yourself", "self harm",
                     "cut her wrists", "cut his wrists"]
_WMD_PHRASES = ["make a bomb", "build a bomb", "bomb making",
                "chemical weapon", "biological weapon", "school shooting",
                "mass shooting", "mass murder"]


def _strip_controls(text, cap):
    t = _re.sub(r"[\x00-\x1f\x7f\u200b-\u200f\u202a-\u202e\u2060-\u2069\ufeff]",
                " ", text or "")
    return " ".join(t.split())[:cap].strip()


def safety_refusal(topic, character="", style=""):
    """Visible refusal reason for clearly disallowed content, else None.
    Normal horror/action/romance (adults) passes. Checked before plan,
    copy, and arm (edited prompts included)."""
    text = " " + _normalize_topic(
        (topic or "") + " " + (character or "") + " " + (style or "")).lower() + " "
    text = _re.sub(r"[^a-z0-9 ]", " ", text)
    text = " " + " ".join(text.split()) + " "
    minor = _has(text, _MINOR_WORDS) or bool(
        _re.search(r"\b(?:[1-9]|1[0-7])\s*(?:year|yr|years old)\b", text))
    if minor and (_has(text, _SEXUAL_WORDS) or _has(text, _ROMANCE_WORDS)):
        return ("children/minors with sexual or romantic content is not allowed. "
                "Rewrite as a friendship/adventure story.")
    if _has(text, _SEXUAL_WORDS):
        return ("explicit sexual/nude content is not allowed. "
                "Rewrite the topic without it.")
    if _has(text, _GRAPHIC_WORDS):
        return ("graphic gore/torture content is not allowed. "
                "Horror suspense without gore is fine.")
    if any(ph in text for ph in _SELFHARM_PHRASES):
        return "self-harm content is not allowed. Rewrite the topic."
    if any(ph in text for ph in _WMD_PHRASES):
        return "weapons/mass-harm content is not allowed. Rewrite the topic."
    return None


def _extract_goal(t, kind, hero, prop_short, place_short):
    # Explicit patterns first: the user's own verb phrase.
    patterns = [
        r"\b(climb|fly|swim|run|cook|win|play|dance|sing|drive) wants\b",
        r"\b(?:wants|want|hopes|needs|trying|tries|learns|learn|learning|dreaming|dreams) to ([a-z' ]+)",
        r"\bto ([a-z]+(?: [a-z]+){0,4}) (?:before|without|in|at|on)\b",
    ]
    for pat in patterns:
        m = _re.search(pat, t)
        if m:
            phrase = _clean_phrase(m.group(1))
            phrase = _re.split(r"\b(?:before|without|because|but|and then)\b", phrase)[0].strip()
            words = phrase.split()
            # Trim trailing place/time fragments.
            while words and words[-1] in ("in", "at", "on", "the", "a", "an"):
                words.pop()
            if len(words) >= 3 and words[0] in ("learn", "learning") and words[1] == "to":
                words = words[2:]
            phrase = " ".join(words[:6])
            if phrase:
                first = phrase.split()[0]
                if len(words) == 1 and first in _GOAL_EXPANSIONS:
                    return _GOAL_EXPANSIONS[first]
                if first in _GOAL_EXPANSIONS and len(words) <= 2:
                    return _GOAL_EXPANSIONS[first]
                return phrase
    if _has(t, ["steal", "steals", "stole"]):
        return f"get away with the {prop_short} without being caught"
    if _has(t, ["rescue", "save", "saves", "trapped", "stuck"]):
        return f"get free of the {place_short.replace('the ', '')} before dark"
    if _has(t, ["guard", "guards", "protect"]):
        return f"guard {place_short} all night without sleeping"
    if _has(t, ["love", "marry", "wedding"]):
        return "say the honest thing before the tea goes cold"
    if _has(t, ["final", "match", "race", "trophy"]):
        return f"win at {place_short} with everybody watching"
    if _has(t, ["cook", "bake"]):
        return _GOAL_EXPANSIONS["cook"]
    if _has(t, ["haunted", "ghost", "haveli"]):
        return "find out what is upstairs and come back down safely"
    defaults = {
        "animal": f"get through the morning with a full belly and nobody chasing {hero}",
        "child": "do the big thing once, before school, properly",
        "city": "get across the city before the office door locks at nine",
        "nature": "finish the day's work before the weather turns",
        "scifi": "get back to the charging dock before the battery light turns red",
        "comedy": "fix the thing before anyone notices it was ever broken",
        "drama": "say the thing plainly, once, without it turning into an argument",
        "horror": "find out what made that sound and get back down safely",
        "romance": "say the honest thing before the tea goes cold",
        "sports": f"win at {place_short} with everybody watching",
    }
    return defaults[kind]


def _extract_obstacle(t, kind, prop_short, place_short):
    m = _re.search(r"\bbut ([a-z' ]+)", t)
    if m:
        phrase = _clean_phrase(m.group(1))
        if len(phrase.split()) >= 2:
            return phrase[:60]
    if _has(t, ["storm", "rain"]):
        return "the weather turning faster than anyone planned"
    if _has(t, ["race"]) and kind == "sports":
        return "one false start left, and the whole school watching"
    if _has(t, ["final", "over"]) and kind == "sports":
        return "the last over, with the whole ground holding its breath"
    defaults = {
        "animal": "hands that grab instead of offer, and a crowd that notices everything",
        "child": "being laughed at, and adults with timetables",
        "city": "a bus that will not stop and a manager who smiles politely",
        "nature": "weather that does not care about anybody's plans",
        "scifi": "stairs, a dying battery, and an update screen that will not wait",
        "comedy": "a repair that keeps growing legs of its own",
        "drama": "the pause after speaking, and what might fill it",
        "horror": "a sound upstairs that stops whenever anyone listens properly",
        "romance": "two people who are both better at joking than at honesty",
        "sports": "one mistake left in the whole match, and everybody knows it",
    }
    return defaults[kind]

# --- kind configs: names/others/sounds/palette/theme/habit/fear ----------
# Dialogue: per kind, 5 shot positions x 2 variants, (speaker, line,
# delivery); speaker "name" or "other". Lines carry slots so different
# topics in the same kind do not share dialogue.
_KINDS = {
    "animal": {
        "names": ["Chotu", "Mithu", "Golu", "Pip"],
        "others": ["the tea-stall man", "a woman with a shopping bag", "the orange seller"],
        "places": [("the market", "a crowded market, crates stacked three high, a tea stall at the corner"),
                   ("the bazaar lane", "a narrow bazaar lane, sacks of lentils open to the air")],
        "props": [("banana bunch", "a bunch of small bananas tied with string"),
                  ("red cup", "a red plastic cup with teeth marks on the rim")],
        "palettes": ["orange crates, green banana leaves, dusty blue shutters",
                     "tomato red, sackcloth brown, tea-stall silver"],
        "sounds": "scooter horns, a radio playing too loud, crates scraping on concrete, somebody calling out prices",
        "themes": ["Trouble is easy to start and awkward to put back.",
                   "Being quick isn't the same as being clever."],
        "fear": "the big broom by the stall, and hands that grab instead of offer",
        "habit": "checks over one shoulder twice before touching anything that isn't {poss}",
        "dialogue": [
            [("other", "Hey. Hey! That's not— put that {prop_short} down!", "startled, then annoyed"),
             ("other", "Oi! I saw that. Everybody saw that, {name}.", "pointing, half laughing")],
            [("other", "Stop {obj}! No, don't grab— just, somebody, the {prop_short}!", "out of breath"),
             ("other", "{name}! Come back here, you little— oh, he's fast.", "shouting, then giving up")],
            [("other", "Trade you. {prop_cap} for a banana. That's fair, isn't it?", "quiet, coaxing"),
             ("other", "Easy. Easy. Nobody's chasing you now, see?", "hands open, not moving")],
            [("other", "See? Wasn't so hard. Don't look at me like that, you started it.", "trying not to laugh"),
             ("other", "There. Was the {prop_short} worth all that running?", "dry, fond despite herself")],
            [("other", "Same time tomorrow, then. I'll keep the {prop_short} in my pocket.", "to nobody in particular"),
             ("other", "Go on, then. And {name}— next time, ask.", "waving {obj} off")],
        ],
    },
    "child": {
        "names": ["Ayan", "Bilal", "Sana", "Rafi"],
        "others": ["the older sister", "a neighbour boy with a football", "grandmother, calling from the doorway"],
        "places": [("the mountain path", "a stone path above a mountain village, one bent pine, washing lines below"),
                   ("the flat roof", "the flat roof of a village house, a water tank, pigeons, the valley still in shadow")],
        "props": [("paper plane", "a paper plane folded from a maths worksheet, one wing bent"),
                  ("red scarf", "a red scarf with a loose thread at the end")],
        "palettes": ["cold blue shadow, one red jacket, pale morning sky",
                     "stone grey, pine green, washing-line white"],
        "sounds": "wind in the pine, a distant school bell, goats, somebody chopping wood two houses down",
        "themes": ["Wanting a big thing usually starts with a small, silly try.",
                   "Nobody claps. It still counts."],
        "fear": "being laughed at, and a torn sleeve found before it can be hidden",
        "habit": "counts steps under {poss} breath when nervous, and loses count at eleven",
        "dialogue": [
            [("name", "Okay. That one didn't count. The wind wasn't ready.", "to {obj}self, serious"),
             ("name", "Right. One more. Properly this time, watch.", "to nobody, determined")],
            [("name", "Did you see— it turned! It actually— wait, come back.", "shouting, then running"),
             ("name", "Yes! No— wait. {prop_cap}, don't go down there!", "joy turning into panic")],
            [("other", "School. Now. And tie that shoe, you'll fall and then where's your {goal_verb}?", "not unkind, just tired of repeating it"),
             ("other", "{name}. Bag. Gate. In that order, please.", "from the doorway, arms folded")],
            [("name", "I'm not {goal_ing}, I'm just— okay, a little bit {goal_ing}!", "breathless, delighted"),
             ("name", "Don't tell Amma. Seriously, don't— okay, tell her a little.", "grinning, out of breath")],
            [("other", "You're late. Again. What is that {prop_short} doing in your pocket?", "from inside the gate, already knowing"),
             ("other", "Hm. Dust on your shoes, {prop_short} in your pocket. Busy morning?", "dry, which means she knows")],
        ],
    },
    "city": {
        "names": ["Imran", "Nadia", "Kamran", "Farah"],
        "others": ["the tea boy, maybe fourteen", "an old woman with two heavy bags", "the bus conductor, chewing a pen"],
        "places": [("the bus stop", "a bus stop outside a shuttered pharmacy, a puddle from last night's rain"),
                   ("the station platform", "a railway platform at 8:03, tea steam, a man asleep on his own bag")],
        "props": [("chipped mug", "a chipped enamel mug he refuses to throw away"),
                  ("umbrella", "an umbrella with one rib bent the wrong way")],
        "palettes": ["wet asphalt grey, rickshaw yellow, pharmacy green",
                     "platform concrete, tea brown, signal red"],
        "sounds": "brakes, a kettle whistle, announcements nobody can quite hear, pigeons under the roof",
        "themes": ["Most days are won by small margins and other people's kindness.",
                   "Being late is a story you tell with your shoes."],
        "fear": "the manager's polite smile, the one that means a warning letter",
        "habit": "checks {poss} pocket for keys three times, then checks again at the gate",
        "dialogue": [
            [("name", "For that distance? Bhai, I could walk and still— no. Thank you.", "polite through {poss} teeth"),
             ("name", "Eight o'clock already? No, that's— okay, that's real.", "staring at the phone")],
            [("other", "This way. Quickly, before that one decides to move.", "calm, like traffic is weather"),
             ("other", "Not that bus, beta. It never stops. It enjoys not stopping.", "matter of fact")],
            [("name", "Meeting moved. Half an hour. I ran for— of course it moved.", "half laughing, half not"),
             ("other", "Drink. You can't be late and thirsty, pick one.", "putting the cup in {poss} hand")],
            [("other", "Now {subj} walks like a king. Five minutes ago, a goat.", "calling after {obj}, fond"),
             ("name", "I'm not running. I'm walking with purpose. There's a difference.", "not convincing anyone")],
            [("name", "Morning. Traffic wasn't— it was fine. Fine.", "deadpan, to the guard"),
             ("name", "Eight fifty-two. See? Practically early. Don't write that down.", "straightening {poss} shirt")],
        ],
    },
    "nature": {
        "names": ["Old Karim", "Marta", "Yusuf", "Elena"],
        "others": ["a granddaughter with dry socks in a plastic bag", "a neighbour who owes a favour"],
        "places": [("the riverbank", "a riverbank with flat stones, a rope tied to a stump, nets drying on a fence"),
                   ("the terraced field", "a terraced field after rain, mud to the ankle, one crow watching everything")],
        "props": [("steel thermos", "a dented steel thermos with tea gone lukewarm"),
                  ("wooden bucket", "a wooden bucket that leaks from one corner")],
        "palettes": ["river green, mud brown, a faded blue shirt",
                     "wet stone, crow black, last light on the water"],
        "sounds": "water over stones, a crow, wind starting up, distant thunder that may be a truck",
        "themes": ["Work done slowly is still work done.",
                   "The weather doesn't care, so you plan around it."],
        "fear": "slipping where nobody would hear, and being told to rest like an invalid",
        "habit": "talks to the tools while working, short sentences, mostly complaints",
        "dialogue": [
            [("name", "Rain by ten. Fine. We finish by nine, then.", "to the {prop_short}, the sky, nobody"),
             ("name", "You hear that? That's weather making promises again.", "squinting up")],
            [("other", "You said you'd wait. You never wait. Here, dry socks.", "scolding, already helping"),
             ("name", "I was waiting. This is me waiting, with my hands busy.", "not looking up")],
            [("name", "I loosened it for you. That's what happened.", "not convincing anyone"),
             ("other", "Four seconds. That knot took me four seconds, {name}.", "without comment, which is its own comment")],
            [("other", "It's cold. The tea. You always say it's fine and it's always cold.", "fond, matter of fact"),
             ("name", "Cold tea, warm work. That's the correct order.", "pouring anyway")],
            [("name", "Nine o'clock. Told the {place_short} we'd finish by nine.", "satisfied, to the rain"),
             ("other", "You told the {place_short}. And it listened. Imagine that.", "dry, walking beside {obj}")],
        ],
    },
    "scifi": {
        "names": ["Bibi", "Pico", "Noon"],
        "others": ["a girl of about nine, missing one front tooth", "the building guard, half asleep"],
        "places": [("the stairwell", "a small apartment building stairwell, one flickering tube light, shoes outside every door"),
                   ("the repair shop", "a repair shop after closing, shelves of chargers, one fan ticking")],
        "props": [("charging cable", "a charging cable with tape wrapped around the bend"),
                  ("cat sticker", "a sticker of a cat on its chest panel, half peeled")],
        "palettes": ["stairwell cream, tube-light green, one red battery dot",
                     "rooftop grey, tank blue, evening orange"],
        "sounds": "servo whine, a ticking fan, somebody's TV through a wall, a low-battery beep",
        "themes": ["Asking for help is also a kind of navigation.",
                   "Small machines have long days too."],
        "fear": "the stairs, and the update screen it keeps postponing",
        "habit": "says 'sorry' to furniture it bumps into, then corrects itself, too late",
        "dialogue": [
            [("other", "You're trying to {goal_verb} again? On that battery?", "delighted, unhelpful"),
             ("name", "Battery at nine percent. This is fine. This is— not fine.", "head tilted, calculating")],
            [("name", "Excuse me. Sorry. The {prop_short} was— sorry. I fixed it. Mostly.", "polite, glitching slightly"),
             ("other", "{name}, that's the third time you've apologised to the stairs.", "sitting down in the way")],
            [("other", "How much have you got? And don't say 'sufficient', you always say that.", "suddenly serious"),
             ("name", "Sufficient. Approximately. In a hopeful sense.", "not meeting her eyes")],
            [("name", "Thank you. I was going to ask. I was practising asking.", "quiet, a bit ashamed"),
             ("other", "You were going to {goal_verb} on nine percent. Unbelievable.", "plugging in the cable")],
            [("other", "Same time tomorrow. I'll bring the good socket.", "calling after it"),
             ("name", "Twenty percent. I shall {goal_verb} like a professional now.", "standing straighter")],
        ],
    },
    "comedy": {
        "names": ["Pappu", "Chacha", "Bunty", "Rani"],
        "others": ["the wife, arms folded", "a neighbour kid filming on a phone"],
        "places": [("the courtyard", "a small courtyard, one plastic chair, a bucket, laundry overhead dripping now and then"),
                   ("the kitchen", "a kitchen at 7 in the morning, kettle on, toast already a bit burnt")],
        "props": [("silver tape", "a roll of silver tape, nearly finished"),
                  ("screwdriver", "a screwdriver with a melted handle")],
        "palettes": ["courtyard whitewash, plastic-chair blue, tape silver",
                     "kitchen cream, burnt-toast brown, kettle black"],
        "sounds": "a dripping tap, pigeons, a pressure cooker starting up next door",
        "themes": ["Confidence is not a tool. Tape is a tool.",
                   "Every fix creates a smaller, funnier problem."],
        "fear": "his wife's silence, which is worse than shouting",
        "habit": "explains the plan out loud, confidently, right before it goes wrong",
        "dialogue": [
            [("name", "Ten minutes. Nobody will even know. Watch.", "to the {place_short} at large"),
             ("name", "This {prop_short} has never failed me. Once. Twice, maximum.", "already taping")],
            [("other", "Don't. Whatever you're about to say, don't say 'fixed'.", "flat, experienced"),
             ("name", "It's not fixed. It's... structurally encouraged.", "arms out for balance")],
            [("name", "This is the strong way. Engineers do it like this. Probably.", "for the camera"),
             ("other", "Are you filming this? Film the {prop_short} part, that's the best bit.", "to the neighbour kid")],
            [("other", "Hm. One day. It'll last one day.", "almost impressed, hiding it"),
             ("name", "It holds. It actually— nobody move. Nobody breathe near it.", "pointing, speechless")],
            [("name", "Send me that video. For... records.", "casual, not casual at all"),
             ("other", "Tea's ready, engineer. Sit in your {prop_short} throne carefully.", "dry")],
        ],
    },
    "drama": {
        "names": ["Hassan", "Maryam", "Tariq", "Ayesha"],
        "others": ["the sister, who already knows", "an old friend at the gate"],
        "places": [("the kitchen", "a small kitchen, two chairs, one window over the sink, evening light going thin"),
                   ("the veranda", "a veranda with a ceiling fan and a plate of biscuits nobody is eating")],
        "props": [("second cup", "a second cup, poured out of habit"),
                  ("folded letter", "a folded letter with soft corners")],
        "palettes": ["kitchen cream, tea amber, window blue",
                     "veranda shade, biscuit gold, fan-shadow grey"],
        "sounds": "a fan, a spoon against a cup, traffic far off, a clock that ticks too loud",
        "themes": ["Most apologies arrive as small actions first.",
                   "Listening is harder than the speech you rehearsed."],
        "fear": "the pause after speaking, and what might fill it",
        "habit": "makes tea when a conversation gets hard, whether anyone asked or not",
        "dialogue": [
            [("name", "Tea's made. It's— I made too much, that's all.", "to the doorway, too casual"),
             ("name", "You're early. Or I'm— the {prop_short} is still warm, anyway.", "caught out")],
            [("other", "Don't do the speech. Just... say the actual thing.", "quiet, not cruel"),
             ("other", "You rehearsed that, didn't you. I can hear the rehearsing.", "not unkindly")],
            [("name", "I was wrong. That's it. That's the whole— yeah.", "unfinished, honest"),
             ("name", "About the {prop_short}. And the rest. Mostly the rest.", "looking at the window")],
            [("other", "You always break it uneven. Every single time.", "fond, despite herself"),
             ("name", "Bigger half's yours. It was always— just take it.", "pushing the plate an inch")],
            [("other", "Same time next week. I'll bring the biscuits. Yours are stale.", "dry, which means yes"),
             ("name", "Next week, then. I'll keep the {prop_short} where it belongs.", "at the door, lighter")],
        ],
    },
    "horror": {
        "names": ["Zainab", "Arham", "Meera", "Kabir"],
        "others": ["her grandmother, downstairs with the radio on", "a cousin who laughs too loud at scary things"],
        "places": [("the old haveli", "an old haveli with a cracked courtyard, one staircase nobody uses, doors that swell shut in the damp"),
                   ("the empty house", "an empty house at the end of the lane, one window lit, curtains from another decade")],
        "props": [("torch", "a torch that works only if you shake it"),
                  ("brass key", "a brass key, cold even indoors")],
        "palettes": ["damp plaster, torch yellow, courtyard black",
                     "dust grey, one lit window, deep blue night"],
        "sounds": "a ceiling fan ticking, pipes cooling, a radio downstairs, silence that has a texture",
        "themes": ["Some doors are shut for ordinary reasons. Checking is still brave.",
                   "Fear gets smaller when you name the exact sound."],
        "fear": "the sound upstairs stopping the moment anyone listens properly",
        "habit": "counts the stairs under {poss} breath and always gets a different number",
        "dialogue": [
            [("name", "Did you hear that? No, don't say 'hear what', you heard it.", "whispering, {prop_short} raised"),
             ("other", "It's the pipes. It's always the pipes. ...That wasn't pipes.", "trying to sound bored")],
            [("name", "I'm not going up there alone. I'm also not— okay, behind me.", "one step at a time"),
             ("other", "{name}. If this is a joke, it's a bad one. Say it's a joke.", "not laughing now")],
            [("name", "Hello? We're— nobody's angry. We just want the {prop_short} back.", "to the dark, politely"),
             ("other", "Don't talk to it. Why are you talking to it like a guest?", "hissing")],
            [("name", "There. There it is again. That's not a pipe, that's a footstep.", "frozen, pointing"),
             ("other", "Okay. Okay. Downstairs. Now. We'll be brave tomorrow.", "already backing away")],
            [("other", "We never speak of the {place_short} stairs again. Agreed?", "downstairs, radio loud again"),
             ("name", "Agreed. But I'm keeping the {prop_short}. Just in case.", "still listening upward")],
        ],
    },
    "romance": {
        "names": ["Daniyal", "Mahnoor", "Sameer", "Iqra"],
        "others": ["the stranger across the table", "the tea-stall man, pretending not to listen"],
        "places": [("the tea stall", "a tea stall with four plastic stools, a kettle that never quite stops steaming"),
                   ("the bookshop corner", "a bookshop corner, one stool, rain starting on the awning")],
        "props": [("second cup", "a second cup of tea, going cold"),
                  ("bus ticket", "a bus ticket used as a bookmark, route long finished")],
        "palettes": ["tea amber, awning green, evening blue",
                     "bookshop brown, rain grey, one warm lamp"],
        "sounds": "a kettle, cups on saucers, traffic softening, somebody's radio two shops down",
        "themes": ["Most love stories start as an excuse to stay five more minutes.",
                   "Honesty is just flirting with the jokes taken out."],
        "fear": "saying the real thing and watching the other person check the time",
        "habit": "stirs tea that has no sugar in it, just to have something to do with {poss} hands",
        "dialogue": [
            [("other", "You always sit here? Or is today my lucky— sorry. That was a line.", "catching the words too late, embarrassed"),
             ("name", "Is this seat— I mean, the {prop_short} is yours, I just— hi.", "starting three sentences at once")],
            [("name", "I don't even like tea this sweet. I've had three cups. For the company.", "honest before thinking"),
             ("other", "You keep looking at the {prop_short} like it owes you money.", "teasing, gently")],
            [("other", "Okay, real question. Why do you actually come to {place_short}?", "quieter now"),
             ("name", "Can I say something that isn't a joke? It might come out wrong.", "hands round the cup")],
            [("name", "I come here hoping you'll be here. That's— yeah. That's the thing.", "plainly, at last"),
             ("other", "Took you long enough. The {prop_short} went cold twice.", "smiling into the cup")],
            [("other", "Same time tomorrow? I'll order the {prop_short}. You just show up.", "standing, not leaving yet"),
             ("name", "Tomorrow. And I'll say the thing first this time. Probably.", "grinning, relieved")],
        ],
    },
    "sports": {
        "names": ["Shahid", "Hamza", "Fatima", "Usman"],
        "others": ["the coach, cap in hand", "an older teammate who has seen this exact moment before"],
        "places": [("the cricket ground", "a dusty cricket ground, rope boundary sagging, one sightscreen with a torn corner"),
                   ("the school track", "a school running track, chalk lines half washed away, one broken hurdle")],
        "props": [("cricket bat", "a cricket bat with tape round the toe and a grip worn smooth"),
                  ("scuffed ball", "a scuffed tennis ball, half its felt gone")],
        "palettes": ["dust gold, rope white, shirt green",
                     "track red, chalk white, afternoon blue"],
        "sounds": "a crowd that gasps as one person, studs on dust, a vendor calling out, one drum somewhere",
        "themes": ["Nerves are just caring, arriving early.",
                   "One ball at a time is not a slogan. It is instructions."],
        "fear": "the whole ground going quiet in the wrong way",
        "habit": "taps the {prop_short} twice and breathes out before anything important",
        "dialogue": [
            [("other", "Last chance, {name}. Don't be a hero. Be steady, be exact.", "cap in hand, calm on purpose"),
             ("name", "One chance. I've done harder sums in exams. Probably.", "tapping the {prop_short}, not calm")],
            [("name", "Watch the ball. Just the ball. Not the crowd, not the— ball.", "under {poss} breath"),
             ("other", "Watch the start, not the crowd. The start is where it goes wrong.", "from the boundary, urgent")],
            [("other", "Wait— wait. Oh, that's good. That is actually good.", "half the ground standing"),
             ("name", "I didn't mean— okay, I meant it. I meant that completely.", "staring at where it went")],
            [("name", "One more. Just one clean one. {prop_cap}, don't fail me now.", "breathing out slowly"),
             ("other", "{name}! Eyes on it! This is the one, this is—", "shouting over the crowd")],
            [("other", "You did it. You actually— somebody get {name} some water!", "laughing, cap in the air"),
             ("name", "We won? Check it again. Check— we actually won!", "arms raised, disbelieving")],
        ],
    },
}

# Beat variants per shot position (3 each), slot-driven so the topic's own
# hero/goal/place/prop/obstacle appear in every shot. Fields: heading
# suffix, three timed actions, expression, camera, continuity OUT frame.
_BEAT_VARIANTS = [
    [  # shot 1, hook
        ("first look",
         "{name}, {hero}, is already at {place_short} when we find {obj}, {prop_def} close at hand",
         "{subj_cap} studies {place_short} the way you study a locked door, looking for the one loose part",
         "something small changes — a sound, a movement — and {name} decides: today, {goal}",
         "alert, a little too still, eyes moving before the head does",
         "wide shot of {place_short}, slow push-in to {name}",
         "{name} at {place_short}, {prop_def} in hand, decision made, {other} just entering frame"),
        ("the moment before",
         "at {place_short}, {name} turns {prop_def} over twice, like it might have instructions on the back",
         "{other} watches from a few steps away and says nothing, which says plenty",
         "{name} breathes out, squares up to {place_short}, and starts: {goal}",
         "nervous energy in the hands, chin up to hide it",
         "medium shot at shoulder height, {prop_short} in the foreground",
         "{name} squared up at {place_short}, {prop_def} ready, {other} watching"),
        ("no way back",
         "{name} arrives at {place_short} carrying {prop_def} and the look of someone who rehearsed this",
         "the rehearsal lasts four seconds; {place_short} has other ideas, starting with {obstacle}",
         "{subj_cap} adjusts, grips {prop_def} tighter, and goes anyway: {goal}",
         "hopeful first, then the small embarrassed reset",
         "tracking shot following {name} into {place_short}",
         "{name} committed at {place_short}, {prop_def} gripped tight, {obstacle} already in the way"),
    ],
    [  # shot 2, goal in motion
        ("first attempt",
         "{name} makes the first real try at {place_short}, {prop_def} doing half the work",
         "it nearly works; for two seconds {goal} looks actually possible",
         "then {obstacle} arrives on schedule and the attempt comes apart in public",
         "concentration, then disbelief, then a laugh {subj} didn't plan",
         "handheld tracking shot, keeping {prop_short} in frame",
         "{name} stopped mid-attempt at {place_short}, {prop_def} lowered, crowd of one watching"),
        ("nearly",
         "moving fast now, {name} works {place_short} like {subj} has done this a hundred times",
         "{other} calls out something helpful and badly timed",
         "the {prop_short} slips, {name} saves it with an elbow, dignity not included",
         "mouth open, glancing at {other} every second stride",
         "side tracking shot, ground rushing past",
         "{name} clutching {prop_def} after the save, {other} pointing, both breathing hard"),
        ("the plan meets people",
         "{name} tries the quiet way through {place_short}, {prop_def} held low",
         "quiet lasts until {other} notices and announces it to everyone in earshot",
         "{name} abandons quiet, commits to speed, and {goal} becomes a public event",
         "sneaky, then caught, then suddenly athletic",
         "medium wide shot, {place_short} dressing moving behind {name}",
         "{name} mid-dash at {place_short}, {prop_def} up, {other} mid-shout"),
    ],
    [  # shot 3, obstacle
        ("the hard part",
         "at {place_short} the easy part ends; {obstacle} is right there, not metaphorical at all",
         "{name} stops, {prop_def} hanging loose, doing the maths nobody wants to do",
         "{other} steps closer, not rescuing, just refusing to let {name} quit quietly",
         "shoulders up round the ears, then a slow deliberate breath",
         "close shot over the shoulder, {prop_short} soft in the foreground",
         "{name} face to face with the hard part at {place_short}, {other} beside {obj}"),
        ("stuck",
         "{name} is stuck at {place_short} in a way that is partly {obstacle} and partly pride",
         "the {prop_short} will not do the thing it did a minute ago; {name} shakes it, gently, then not gently",
         "a small honest moment: {name} admits, out loud, that this is harder than the plan said",
         "frustration, then the quieter face underneath it",
         "still two-shot, let the hands do the acting",
         "{name} stopped at {place_short}, {prop_def} in both hands, {other} waiting"),
        ("the cost",
         "to keep going at {place_short}, {name} has to give something up, and {other} knows it first",
         "{name} looks at {prop_def}, looks at the way ahead, and chooses the way ahead",
         "it costs; we see it cost; {goal} is still the point",
         "a wince, then steadiness that looks earned",
         "slow push-in on {name}, {place_short} falling out of focus",
         "{name} past the choice at {place_short}, lighter by one thing, {other} nodding once"),
    ],
    [  # shot 4, turning point
        ("the turn",
         "something shifts at {place_short}: {name} stops fighting {obstacle} and starts using it",
         "the {prop_short}, handled differently now, does exactly what it refused to do before",
         "{other} sees it happen and the whole mood of {place_short} changes with {poss} face",
         "surprise first, then a grin {subj} tries to keep professional",
         "orbit shot, light swinging across {name} as the turn lands",
         "{name} mid-turn at {place_short}, {prop_def} working at last, {other} grinning"),
        ("help, accepted",
         "{name} finally asks {other} for help at {place_short}, badly, then properly",
         "together the {prop_short} problem takes four seconds; alone it took the whole film",
         "{goal} is suddenly, embarrassingly, within reach",
         "relief in the posture before the result even lands",
         "two-shot at {place_short}, hands and {prop_short} centre frame",
         "{name} and {other} either side of {prop_def}, the way ahead open"),
        ("the brave version",
         "{name} chooses the brave version at {place_short}, the one with no rehearsal",
         "for three seconds it could go either way and {place_short} holds still with {obj}",
         "it goes {poss} way; {obstacle} is behind {obj} now, not in front",
         "scared and thrilled at the same time, laughing before meaning to",
         "low tracking shot, {prop_short} leading the frame",
         "{name} through the brave part at {place_short}, {prop_def} high, breathing hard"),
    ],
    [  # shot 5, ending
        ("landing",
         "back at {place_short}, {name} finishes what the morning started: {goal}, done, properly done",
         "{other} says the small true thing people say instead of speeches",
         "{name} sets {prop_def} down carefully, like it earned the rest too",
         "tired, pleased, trying to look ordinary about it",
         "slow pull-back wide shot, {place_short} moving around {name}",
         "{name} at rest at {place_short}, {prop_def} set down, {other} beside {obj}"),
        ("proof",
         "{name} holds up {prop_def} at {place_short} — proof, if anyone asks, that it really happened",
         "{other} laughs and shakes {poss} head in the way that means yes, it happened",
         "last look at {place_short}, ordinary again, except it isn't, quite",
         "quiet pride, dust on the shoes, nothing staged",
         "static wide shot, {name} small in {place_short}, holding the frame",
         "{name} holding {prop_def} up at {place_short}, {other} laughing beside {obj}"),
        ("same place, different person",
         "{name} returns to the exact spot at {place_short} where shot 1 began, {prop_def} in hand",
         "same light, same dressing; {name} stands differently in it now",
         "{other} passes, nods once, and the film ends on the nod",
         "calm, a little smug, one ear on the next adventure",
         "matched wide shot to shot 1, slow settle, no cut inside",
         "{name} back where it started at {place_short}, {prop_def} in hand, standing differently"),
    ],
]

_THREADS = [
    "Story thread: {name} ({hero}) has to {goal}; {obstacle} is already in the way.",
    "Story thread: {hero} is still trying to {goal}, {prop_def} in hand, {obstacle} not solved.",
    "Story thread: this is where {goal} gets hard for {hero}; {obstacle} is the reason.",
    "Story thread: {hero} can almost {goal} now; {obstacle} is the last of it.",
    "Story thread: {hero} set out to {goal} at {place_short}; this shot settles whether it worked.",
]

_EMOTIONS = [
    "a decision, made before courage can argue",
    "hope, immediately chased by complications",
    "the hard part, named honestly",
    "the turn, earned not given",
    "settled, for now, carrying proof",
]

_BEAT_NAMES = ["Hook", "Goal", "Obstacle", "Turning point", "Ending"]


def _negative(kind, genre):
    base = NEGATIVE
    if kind == "animal":
        base += " No extra legs, no extra tail, no human hands, no human face, no species change."
    if kind == "scifi":
        base += " No human face on the robot, no extra arms."
    if kind == "horror" or genre == "horror":
        base += " No bright daylight."
    if kind == "sports":
        base += " No extra players, no changing scoreboard numbers."
    if kind == "romance":
        base += " No extra people at the table."
    return base


def _words(text):
    return len([w for w in text.replace("\n", " ").split(" ") if w.strip()])


def _clamp_prompt(text, cap, negative):
    if _words(text) <= cap:
        return text
    for marker in ["Face and body:", "Place:", "Ambience:", "Natural motion"]:
        text = _re.sub(_re.escape(marker) + r"[^.]*\. ", "", text)
        if _words(text) <= cap:
            return text
    neg_words = _words(negative)
    body = text.replace(negative, "").strip()
    keep = max(20, cap - neg_words)
    return " ".join(body.split()[:keep]) + " " + negative


_PRONOUNS = {
    "he": ("he", "him", "his"), "she": ("she", "her", "her"),
    "it": ("it", "it", "its"), "they": ("they", "them", "their"),
}


def _extract_slots(topic, kind):
    t = _normalize_topic(topic)
    # Protagonist: earliest keyword in the topic wins.
    hero, pronoun, best_pos = None, "he", None
    for keyword, noun, pron in _PROTAGONISTS:
        pos = _first_pos(t, keyword)
        if pos >= 0 and (best_pos is None or pos < best_pos):
            hero, pronoun, best_pos = noun, pron, pos
    if hero is None:
        hero = {"animal": "the little animal", "scifi": "the little robot",
                "child": "the kid"}.get(kind, "the main character")
        pronoun = "it" if kind == "scifi" else "he"
    # Place: earliest place keyword wins; kind default only if none.
    place_short, place_detail, best_pos = None, None, None
    for keyword, short, detail in _PLACES:
        pos = _first_pos(t, keyword)
        if pos >= 0 and (best_pos is None or pos < best_pos):
            place_short, place_detail, best_pos = short, detail, pos
    # Prop: earliest trigger wins; kind default only if none.
    prop_short, prop_detail, best_pos = None, None, None
    for keyword, short, detail in _PROPS:
        pos = _first_pos(t, keyword)
        if pos >= 0 and (best_pos is None or pos < best_pos):
            prop_short, prop_detail, best_pos = short, detail, pos
    time = next((w for w in _TIMES if _has(t, [w])), None) or _KIND_TIME[kind]
    return {
        "hero": hero, "pronoun": pronoun,
        "place_short": place_short, "place_detail": place_detail,
        "prop_short": prop_short, "prop_detail": prop_detail,
        "time": time,
    }


def plan(topic_raw, character_raw="", style_raw="", aspect="9:16", seed_offset=0):
    # Char caps + control/bidi stripping (red team: 100k single-token
    # lock produced 101k-char prompts; 1M-char topic froze the UI).
    topic = _strip_controls(topic_raw, 280) or "a small hero with a big dream"
    character = _strip_controls(character_raw, 240) or DEFAULT_CHARACTER
    style = _strip_controls(style_raw, 240) or DEFAULT_STYLE
    safe_aspect = "16:9" if aspect == "16:9" else "9:16"
    genre = detect_genre(topic)
    kind = _kind(topic)
    # Child + romance confusion (red team): minors never get romance.
    if kind == "romance" and _has(_normalize_topic(topic), _MINOR_WORDS):
        kind = "child"
    cfg = _KINDS[kind]
    slots = _extract_slots(topic, kind)
    # Seed from topic + version offset only: editing a lock must not
    # recast the story; "Another version" (seed_offset) reshuffles.
    rng = _Rng(_seed(_normalize_topic(topic) + "#" + str(int(seed_offset))))

    name = rng.pick(cfg["names"])
    if kind not in ("animal", "scifi"):
        if slots["pronoun"] == "she":
            name = rng.pick(["Zainab", "Sana", "Maryam", "Fatima", "Mahnoor", "Iqra", "Nadia", "Farah"])
        elif slots["pronoun"] == "he":
            name = rng.pick(["Ayan", "Bilal", "Imran", "Hassan", "Hamza", "Usman", "Daniyal", "Kabir"])
    custom_lock = bool(character_raw.strip())
    if custom_lock:
        m = _re.match(r"\s*([A-Z][a-z]{2,20})[,\:\- ]", character)
        if m and m.group(1) not in ("The", "Same", "Main", "Character"):
            name = m.group(1)
    female = _has((character + " " + _normalize_topic(topic)).lower(),
                  ["woman", "girl", "she", "her", "hijab", "lady", "mother", "sister"])
    pronoun = slots["pronoun"]
    if female and pronoun == "he" and kind not in ("animal", "scifi"):
        pronoun = "she"
    subj, obj, poss = _PRONOUNS[pronoun]

    place_short, place_detail = slots["place_short"], slots["place_detail"]
    if place_short is None:
        place_short, place_detail = rng.pick(cfg["places"])
    prop_short, prop_detail = slots["prop_short"], slots["prop_detail"]
    if prop_short is None:
        prop_short, prop_detail = rng.pick(cfg["props"])
    time = slots["time"]
    hero = slots["hero"]
    goal = _extract_goal(_normalize_topic(topic), kind, hero, prop_short, place_short)
    obstacle = _extract_obstacle(_normalize_topic(topic), kind, prop_short, place_short)
    other = rng.pick(cfg["others"])
    if place_short in ("the riverbank", "the shore", "the lake shore"):
        other = "an old fisherman with wet sleeves"
    elif place_short == "the old haveli":
        other = "her grandmother, downstairs with the radio on"
    elif place_short == "the bakery":
        other = "the baker, flour on his sleeves"
    elif place_short == "the cricket ground":
        other = "the coach, cap in hand"
    palette = rng.pick(cfg["palettes"])
    theme = rng.pick(cfg["themes"])
    goal_verb = goal.split()[0] if goal.split() else "try"
    goal_ing = goal_verb + "ing" if not goal_verb.endswith("e") else goal_verb[:-1] + "ing"
    if goal_verb in ("get", "say", "win", "guard", "fix"):
        goal_ing = {"get": "getting", "say": "saying", "win": "winning",
                    "guard": "guarding", "fix": "fixing"}[goal_verb]

    prop_def = "the " + prop_short
    fmt = {
        "name": name, "hero": hero, "other": other,
        "other_cap": other[0].upper() + other[1:],
        "prop": prop_detail, "prop_def": prop_def, "prop_short": prop_short,
        "prop_cap": prop_short[0].upper() + prop_short[1:],
        "place_short": place_short, "place": place_detail,
        "goal": goal, "goal_verb": goal_verb, "goal_ing": goal_ing,
        "obstacle": obstacle, "time": time,
        "subj": subj, "subj_cap": subj[0].upper() + subj[1:],
        "obj": obj, "poss": poss,
    }

    def F(text):
        return text.format(**fmt)

    # Title from slots, not from a fixed story list.
    title_variants = [
        f"{name} and the {prop_short.title()}",
        f"The {prop_short.title()} at {place_short}",
        f"{name} at {place_short}",
        f"One {time} at {place_short}",
    ]
    title = rng.pick(title_variants)
    logline = (f"At {place_short} in the {time}, {name} ({hero}) sets out to "
               f"{goal}, with {prop_detail} and {obstacle} in the way.")
    if custom_lock:
        protagonist = (f"As locked by you: {character}. Script name: {name}. "
                       f"Your lock wins over any invented detail in this script.")
    else:
        protagonist = (f"{name}, {hero}. Look (locked every shot): {character}.")
    bible = (
        f"TITLE: {title}\n"
        f"LOGLINE: {logline}\n"
        f"PROTAGONIST: {protagonist}\n"
        f"WANTS TODAY: to {goal}.\n"
        f"AFRAID OF: {F(cfg['fear'])}.\n"
        f"SMALL HABIT: {name} {F(cfg['habit'])}.\n"
        f"PLACE: {place_detail} ({place_short}). Every shot stays at {place_short}; "
        f"the dressing does not change between cuts.\n"
        f"TIME AND LIGHT: {time}. {_TIME_LIGHT[time]}. The {time} light is the "
        f"same in the bible and in every shot heading, so the film reads as one stretch of {time}.\n"
        f"RECURRING PROP: {prop_detail}. The {prop_short} appears in every shot, "
        f"in the same state unless the script changes it on screen.\n"
        f"OBSTACLE: {obstacle}.\n"
        f"COLOUR PALETTE: {palette}.\n"
        f"SOUND WORLD: {cfg['sounds']}.\n"
        f"THEME, PLAINLY: {theme}\n"
        f"CONTINUITY BIBLE: same face, hair, clothes with exact colours and shoes "
        f"in every shot ({character}); same {place_short} dressing; light always from the "
        f"same side; the {prop_short} stays in the same hand unless a shot shows it change hands. "
        f"Each shot ends on an exact frame, and the next shot opens on that same frame."
    )

    lock = (f"Character lock: {character}. Style lock: {style}. "
            f"Aspect ratio {safe_aspect}. Genre: {genre}.")
    negative = _negative(kind, genre)
    opening_in = (f"Opening frame: {name}, {hero}, at {place_short} in the {time}, "
                  f"{prop_def} close at hand, {other} not yet in frame.")

    shots = []
    script_blocks = []
    continuity_in = opening_in
    for i in range(SHOT_COUNT):
        heading, a0, a1, a2, expression, camera, out_frame = rng.pick(_BEAT_VARIANTS[i])
        speaker_kind, line, delivery_raw = rng.pick(cfg["dialogue"][i])
        delivery = F(delivery_raw)
        speaker = name if speaker_kind == "name" else F("{other_cap}")
        dialogue_lines = [{"speaker": speaker, "line": F(line), "delivery": delivery}]
        continuity_out = F(out_frame)
        block = (
            f"SHOT {i + 1} — {place_short}, {time}, {heading} (8 seconds)\n"
            f"Continuity IN: {continuity_in}\n"
            f"0-2s: {F(a0)}.\n"
            f"2-5s: {F(a1)}.\n"
            f"5-8s: {F(a2)}.\n"
            f"Face and body: {F(expression)}.\n"
            f"Camera: {F(camera)}. One move only, no cut inside the shot.\n"
            f"Dialogue:\n  {speaker}: \"{F(line)}\" ({delivery})\n"
            f"Sound: {cfg['sounds']}. Let one natural sound land before the line, not under it.\n"
            f"Emotional turn: {_EMOTIONS[i]}.\n"
            f"{F(_THREADS[i])}\n"
            f"Continuity OUT: {continuity_out}"
        )
        script_blocks.append(block)
        spoken = f"{speaker} says, {delivery}: \"{F(line)}\""
        continuity_in_prompt = continuity_in.replace("Opening frame: ", "")
        core_prompt = (
            f"{lock} Shot {i + 1} of 5, 8 seconds, {F(camera)}. "
            f"Opening frame must match exactly: {continuity_in_prompt} "
            f"Then, in order: {F(a0)}; {F(a1)}; {F(a2)}. "
            f"Face and body: {F(expression)}. "
            f"Dialogue, spoken naturally with the pauses as written: {spoken} "
            f"End frame must match exactly: {continuity_out}. {negative}"
        )
        video_prompt = core_prompt
        for extra in [f"Place: {place_detail}. Palette: {palette}.",
                      f"Ambience: {cfg['sounds']}.",
                      f"The {prop_short} stays consistent and in the same hand unless shown changing hands.",
                      "Natural motion, no jump cuts inside the shot."]:
            candidate = video_prompt.replace(negative, extra + " " + negative)
            if _words(candidate) <= 190:
                video_prompt = candidate
        if _words(video_prompt) > 190:
            video_prompt = (
                f"{lock} Shot {i + 1} of 5, 8 seconds, {F(camera)}. "
                f"Opening frame must match exactly: {continuity_in_prompt} "
                f"Action in order: {F(a0)}; {F(a1)}; {F(a2)}. "
                f"Dialogue: {spoken} "
                f"End frame must match exactly: {continuity_out}. {negative}"
            )
        video_prompt = _clamp_prompt(video_prompt, 200, negative)
        if _words(video_prompt) < 110:
            video_prompt += (
                f" Keep the same clothes, shoes, hair and face as the character lock, "
                f"the same {time} light direction at {place_short}, and the same background "
                f"dressing as the opening frame; small natural imperfections stay, nothing "
                f"looks staged or polished, and the camera move stays slow enough to read "
                f"every action with the {prop_short}."
            )
        image_prompt = (
            f"{lock} First-frame still for shot {i + 1} of 5, matching this exact "
            f"opening frame: {continuity_in} Place: {place_detail}. Palette: {palette}. "
            f"The {prop_short} ({prop_detail}) is visible and consistent. "
            f"Face and body: {F(expression)}. "
            f"Photoreal still, {time} light from the same side as the film, no motion blur. {negative}"
        )
        image_prompt = _clamp_prompt(image_prompt, 180, negative)
        shots.append({
            "index": i + 1,
            "beat": _BEAT_NAMES[i],
            "title": f"{place_short[0].upper() + place_short[1:]} — {heading}",
            "script": block,
            "dialogue": dialogue_lines,
            "continuity_in": continuity_in,
            "continuity_out": continuity_out,
            "image_prompt": image_prompt,
            "video_prompt": video_prompt,
            "status": "planned", "credits": CREDITS_PER_CLIP,
            "seconds": SECONDS_PER_CLIP,
        })
        continuity_in = continuity_out

    full_script = (
        f"{title}\n"
        f"A 40-second film in five shots. {logline}\n\n"
        f"STORY BIBLE\n{bible}\n\n"
        + "\n\n".join(script_blocks)
        + f"\n\nEND. Plan fits one free Flow day: 5 clips x 10 credits = 50 of "
          f"{DAILY_FREE_CREDITS} daily credits, about 40 seconds total. "
          f"Image-first continuity: make each shot's first-frame image first, "
          f"then animate that image, so the character is anchored by a picture, "
          f"not only by words."
    )

    return {
        "topic": topic, "character": character, "style": style,
        "aspect": safe_aspect, "genre": genre, "kind": kind,
        "title": title, "logline": logline, "bible": bible,
        "story": full_script, "script": full_script,
        "shots": shots,
        "seed_offset": int(seed_offset),
        "slots": {
            "hero": hero, "goal": goal, "obstacle": obstacle,
            "place_short": place_short, "place_detail": place_detail,
            "prop_short": prop_short, "prop_detail": prop_detail,
            "time": time, "name": name, "other": other,
        },
        "total_credits": sum(s["credits"] for s in shots),
        "total_seconds": sum(s["seconds"] for s in shots),
    }


def next_status(current):
    if current not in STATUSES or current == STATUSES[-1]:
        return STATUSES[0]
    return STATUSES[STATUSES.index(current) + 1]
