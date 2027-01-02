package com.workspacehub.launcher

import org.json.JSONObject

/** The colors of a palette that a theme picks from. They are kept with it, so that it looks the same on another phone. */
data class Pool(val name: String, val colors: List<Blend>) {
    override fun toString() = name.replace('|', ' ') + "|" + colors.joinToString(",")

    companion object {
        fun of(palette: Palette) = Pool(palette.name, palette.colors.map { it.second })
        fun read(text: String?): Pool? = text?.let { Pool(it.substringBeforeLast('|').take(40), it.substringAfterLast('|').split(',').mapNotNull(Blend::read).take(40)) }?.takeIf { it.colors.isNotEmpty() }
    }
}

/** The colors behind and of one app's logo. Null is whatever the theme gives it. */
data class Roll(val ground: Blend? = null, val logo: Blend? = null)

/**
 * The part of a theme that gives each app colors of its own: from which palettes, if any, and which of them you chose yourself, by the key of the app.
 * The same [seed] always gives the same colors.
 */
data class Dice(val ground: Pool? = null, val logo: Pool? = null, val seed: Int = 0, val picks: Map<String, Roll> = emptyMap()) {
    val on get() = ground != null || logo != null

    /** The colors of [key], where [under] is what is behind its logo if that doesn't come from a palette. With [duo] a logo can have a color you chose without a palette. */
    fun of(key: String, under: Blend?, duo: Boolean = false): Roll {
        val own = picks[key]
        val back = if (ground == null) null else own?.ground ?: ground.colors[start(key, 7, ground)]
        val front = if (logo == null) own?.logo.takeIf { duo } else own?.logo ?: seen(logo, start(key, 13, logo), back ?: under)
        return Roll(back, front)
    }

    private fun start(key: String, salt: Int, pool: Pool) = ((key.hashCode() * 31 + seed) * 31 + salt).let { it xor (it ushr 15) }.mod(pool.colors.size)

    fun toMap(): Map<String, Any?> = mapOf("dice.ground" to ground?.toString(), "dice.logo" to logo?.toString(), "dice.seed" to "$seed", "dice.picks" to picks.takeIf { it.isNotEmpty() }?.let { all ->
        JSONObject().also { json -> for ((key, roll) in all) json.put(key, JSONObject().putOpt("ground", roll.ground?.toString()).putOpt("logo", roll.logo?.toString())) }.toString()
    })

    companion object {
        /** How much a logo has to differ from what is behind it. */
        const val SEEN = 2.4f

        /** The first color of [pool] from number [from] on that shows on [ground], or the one that shows best. */
        fun seen(pool: Pool, from: Int, ground: Blend?): Blend {
            val order = pool.colors.indices.map { pool.colors[(from + it) % pool.colors.size] }
            if (ground == null) return order[0]
            return order.firstOrNull { apart(it, ground) >= SEEN } ?: order.maxBy { apart(it, ground) }
        }

        private fun ends(blend: Blend) = listOfNotNull(blend.first, blend.second).map { androidx.compose.ui.graphics.Color(it) } + blend.middle
        fun apart(a: Blend, b: Blend): Float = ends(a).minOf { one -> ends(b).minOf { contrast(one, it) } }

        fun readPicks(text: String?): Map<String, Roll> = runCatching {
            val json = JSONObject(text!!)
            json.keys().asSequence().associateWith { key -> json.getJSONObject(key).let { Roll(Blend.read(it.optString("ground")), Blend.read(it.optString("logo"))) } }.filterValues { it != Roll() }
        }.getOrDefault(emptyMap())

        fun read(map: Map<String, *>) = Dice(Pool.read(map["dice.ground"] as? String), Pool.read(map["dice.logo"] as? String), (map["dice.seed"] as? String)?.toIntOrNull() ?: 0, readPicks(map["dice.picks"] as? String))
    }
}
