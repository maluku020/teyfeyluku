package com.maluku.luku.player

/**
 * Een tijd kiezen op de tijdlijn met de afstandsbediening: ◀▶ schuift alleen het doel op, loslaten = springen.
 * Bewust zonder Android erin, zodat de testbank hem los kan narekenen.
 */
class Spoelen {
    /** De gekozen tijd, of null als er niet geschoven wordt. */
    var doel: Long? = null
        private set
    private var laatste = 0L

    /**
     * Knop omlaag. [eerste] = net ingedrukt (geen herhaling), [nu] = tijd van de toets, [ingedrukt] = hoelang al vast (ms).
     * Na [stop] doen herhalingen niets meer, tot je de knop opnieuw indrukt.
     */
    fun druk(verder: Boolean, eerste: Boolean, nu: Long, ingedrukt: Long, positie: Long, duur: Long): Long? {
        val basis = doel ?: if (eerste) maxOf(0, positie) else return null
        if (!eerste && nu - laatste < TEMPO) return doel
        laatste = nu
        val stap = if (eerste) 10_000L else stap(ingedrukt)
        // Niet per ongeluk helemaal naar het einde: dan begon meteen de volgende aflevering
        val grens = if (duur > 0) maxOf(basis, duur - EINDE) else Long.MAX_VALUE
        doel = if (verder) minOf(basis + stap, grens) else maxOf(0, basis - stap)
        return doel
    }

    /** Losgelaten: geeft de tijd waar de film heen moet (null = niets gekozen). */
    fun los(): Long? = doel.also { doel = null }

    /** Toch niet: blijven waar je was. */
    fun stop() { doel = null }

    companion object {
        /** Hoogstens 10 stappen per seconde (een tv-toestel herhaalt een toets sneller, dan is er niet te mikken). */
        const val TEMPO = 100L
        const val EINDE = 10_000L

        /** Hoe langer vast, hoe groter de stap. */
        fun stap(ingedrukt: Long): Long = when {
            ingedrukt < 1_000 -> 10_000
            ingedrukt < 2_000 -> 20_000
            ingedrukt < 3_500 -> 30_000
            else -> 60_000
        }
    }
}
