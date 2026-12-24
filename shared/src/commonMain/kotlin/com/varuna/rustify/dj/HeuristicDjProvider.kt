package com.varuna.rustify.dj

/**
 * Heuristic provider (offline, no LLM). Interprets simple requests with rules (bilingual es/en) and
 * maps them to seeds + an intro phrase. Does no network: it only produces a [DjPlan] with [DjSeed]s
 * that the [DjEngine] resolves later (radio/related/search).
 *
 * The intro is generated in the app/system language ([DjContext.language]); keyword matching is
 * bilingual. (The spoken autonomous DJ uses [DjPhrases], which honours the voice language.)
 */
class HeuristicDjProvider : DjProvider {

    override suspend fun plan(context: DjContext, request: String): DjPlan {
        val originalRequest = request.trim()
        val req = originalRequest.lowercase()
        val ru = context.language.startsWith("ru")
        val es = context.language.startsWith("es")
        fun l(ruText: String, esText: String, enText: String) = when { ru -> ruText; es -> esText; else -> enText }
        fun l(esText: String, enText: String) = when { ru -> "Подбираю музыку под твой запрос"; es -> esText; else -> enText }

        val seeds = mutableListOf<DjSeed>()
        val introParts = mutableListOf<String>()

        // 1) "más de X" / "more X" / "like X".
        extractMoreOf(originalRequest)?.let { target ->
            seeds += DjSeed(DjSeed.Type.ARTIST, target)
            introParts += l("Добавляю больше музыки $target", "Poniendo más de $target", "Playing more $target")
        }

        // Russian requests commonly name an artist as "музыку группы X" or "песни группы X".
        // Searching the whole sentence as a track title produced unrelated matches.
        extractRussianArtist(originalRequest)?.let { artist ->
            if (seeds.none { it.type == DjSeed.Type.ARTIST }) {
                seeds += DjSeed(DjSeed.Type.ARTIST, artist)
                introParts += l("Подбираю песни группы $artist", "Buscando música de $artist", "Finding music by $artist")
            }
        }

        // 2) Approximate vibe and genre from the user's words, preserving Russian search terms.
        val vibe = detectVibe(req, ru, es)
        if (vibe != null) {
            seeds += DjSeed(DjSeed.Type.MOOD, vibe.query)
            introParts += vibe.intro
        }
        val genre = detectGenre(req, ru)
        if (genre != null && seeds.none { it.type == DjSeed.Type.MOOD && it.value == genre }) {
            seeds += DjSeed(DjSeed.Type.MOOD, genre)
            introParts += if (ru) "Добавляю $genre" else "Adding $genre"
        }

        // 3) Discovery vs familiar.
        val discovery = req.containsAny("нов", "открой", "неизвест", "открыти", "discover", "nuevo", "new music", "surprise")
        val familiar = req.containsAny("знаком", "любим", "избран", "как обычно", "conocid", "familiar", "favorit", "lo de siempre", "my favor")

        if (discovery) {
            // The app language is a soft discovery preference, not a hard filter. For Russian UI,
            // add a Russian-language catalogue seed alongside the user's recent artists.
            context.topArtists.take(3).forEach { seeds += DjSeed(DjSeed.Type.ARTIST, it) }
            val languageSeed = when {
                context.language.startsWith("ru") -> "русская музыка"
                context.language.startsWith("es") -> "música en español"
                context.language.startsWith("ja") -> "日本の音楽"
                context.language.startsWith("en") -> "English music"
                else -> null
            }
            languageSeed?.let { seeds += DjSeed(DjSeed.Type.MOOD, it) }
            if (seeds.isNotEmpty()) {
                introParts += when {
                    context.language.startsWith("ru") -> "Ищу новые треки в твоём вкусе"
                    es -> "Buscando música nueva para ti"
                    else -> "Digging up something new for you"
                }
            }
        }
        if (familiar) {
            context.topTracks.take(3).forEach { seeds += DjSeed(DjSeed.Type.TRACK, it) }
            introParts += l("Volviendo a lo que ya te gusta", "Back to what you already love")
        }

        // Anything else asked for is asked for as it was written; it used to be ignored in silence, and
        // "sunset drive" got more of whatever was playing.
        if (seeds.isEmpty() && req.isNotBlank()) {
            seeds += DjSeed(DjSeed.Type.QUERY, request.trim())
            introParts += l("Buscando música para «${request.trim()}»", "Finding music for “${request.trim()}”")
        }

        // 4) Base seed: now playing, or the user's top tracks if nothing is playing.
        if (seeds.isEmpty()) {
            context.nowPlaying?.let {
                seeds += DjSeed(DjSeed.Type.TRACK, it)
                introParts += l("Continuando el hilo de lo que suena", "Keeping the vibe of what's playing")
            }
            if (seeds.isEmpty()) {
                context.topTracks.firstOrNull()?.let { seeds += DjSeed(DjSeed.Type.TRACK, it) }
                context.topArtists.take(2).forEach { seeds += DjSeed(DjSeed.Type.ARTIST, it) }
                if (seeds.isNotEmpty()) introParts += l("Montando una sesión con tu estilo", "Putting together a set in your style")
            }
        }

        val intro = when {
            introParts.isNotEmpty() -> introParts.joinToString(". ") + "."
            else -> l("Aquí tu DJ. Vamos con una selección para ti.", "Here's your DJ. Let's spin a selection for you.")
        }
        return DjPlan(intro = intro, seeds = seeds)
    }

    private data class Vibe(val query: String, val intro: String)

    private fun detectVibe(req: String, ru: Boolean, es: Boolean): Vibe? {
        fun l(ruText: String, esText: String, enText: String) = when { ru -> ruText; es -> esText; else -> enText }
        return when {
            // Focus and workout are their own moods: folded into "chill" and "party" they got lo-fi beats
            // for studying and dance pop for the gym, which is close but not what was asked.
            req.containsAny("учеб", "концентр", "сосредоточ", "работ", "study", "estudiar", "focus", "concentr", "trabaj", "work mode") ->
                Vibe(if (ru) "музыка для концентрации" else "focus", l("Музыка для концентрации", "Algo para concentrarse", "Something to focus to"))
            req.containsAny("тренир", "спорт", "бег", "зал", "workout", "gym", "entren", "correr", "running") ->
                Vibe(if (ru) "энергичная музыка для тренировки" else "workout", l("Энергичная музыка для тренировки", "A tope para entrenar", "Workout mode"))
            req.containsAny("спокой", "расслаб", "отдых", "вечер", "tranquil", "chill", "relax", "calma", "suave") ->
                Vibe(if (ru) "спокойная музыка" else "chill", l("Что-нибудь спокойное и расслабляющее", "Bajando el ritmo", "Slowing things down"))
            req.containsAny("энерг", "танц", "драйв", "вечерин", "дискотек", "energí", "energy", "fiesta", "party", "hype", "baila", "dance") ->
                Vibe(if (ru) "энергичная танцевальная музыка" else "party", l("Добавляю энергии и драйва", "Subiendo la energía", "Turning up the energy"))
            req.containsAny("груст", "меланхол", "печаль", "triste", "sad", "melanc", "llov", "rain") ->
                Vibe(if (ru) "грустная меланхоличная музыка" else "sad", l("Что-нибудь меланхоличное", "Poniendo algo más melancólico", "Going a bit more melancholic"))
            req.containsAny("весёл", "весел", "радост", "позитив", "feliz", "happy", "alegr", "good vibes") ->
                Vibe(if (ru) "весёлая позитивная музыка" else "happy", l("Позитивная музыка для хорошего настроения", "Poniendo buen rollo", "Bringing the good vibes"))
            else -> null
        }
    }

    /**
     * Extracts the target of a request like "más de X" / "more X" / "like X".
     * Returns the text after the marker, or null if it does not apply.
     */
    private fun extractMoreOf(req: String): String? {
        val markers = listOf("больше песен ", "больше музыки ", "побольше ", "похожее на ", "как у ", "más de ", "mas de ", "más como ", "mas como ", "more of ", "more like ", "more from ", "more ", "like ", "similar a ", "parecido a ")
        val lowered = req.lowercase()
        for (m in markers) {
            val i = lowered.indexOf(m)
            if (i >= 0) {
                val rest = req.substring(i + m.length).trim().trimEnd('.', '!', '?', ',')
                if (rest.isNotBlank() && rest.length in 2..60) return rest
            }
        }
        return null
    }

    private fun detectGenre(req: String, ru: Boolean): String? = when {
        req.containsAny("русский рок", "рок", "rock", "alternative rock") -> if (ru) "русский рок" else "rock"
        req.containsAny("рэп", "хип-хоп", "хип хоп", "rap", "hip hop") -> if (ru) "рэп" else "rap"
        req.containsAny("металл", "metal", "heavy metal") -> if (ru) "метал" else "metal"
        req.containsAny("джаз", "jazz") -> if (ru) "джаз" else "jazz"
        req.containsAny("электрон", "техно", "хаус", "electronic", "techno", "house") -> if (ru) "электронная музыка" else "electronic music"
        req.containsAny("инди", "indie") -> if (ru) "инди музыка" else "indie music"
        req.containsAny("классик", "classical") -> if (ru) "классическая музыка" else "classical music"
        else -> null
    }

    private fun extractRussianArtist(req: String): String? {
        val markers = listOf("музыку группы ", "песни группы ", "треки группы ", "музыку исполнителя ", "песни исполнителя ", "треков группы ")
        val lowered = req.lowercase()
        for (marker in markers) {
            val at = lowered.indexOf(marker)
            if (at >= 0) {
                val name = req.substring(at + marker.length).trim().trimEnd('.', '!', '?', ',')
                if (name.length in 2..60) return name
            }
        }
        return null
    }

    private fun String.containsAny(vararg needles: String): Boolean =
        needles.any { this.contains(it) }
}
