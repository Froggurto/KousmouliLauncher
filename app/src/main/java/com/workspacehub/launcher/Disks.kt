package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

/** How All apps shows your apps. */
enum class AppsView(val title: String, val about: String) {
    Disks("Disks, one after another", "Scroll up and down between them."),
    Pie("One pie with slices", "Every app around the middle, in as many rings as it takes."),
    Folders("Folders", "One folder for each genre, color or few letters."),
    Honeycomb("One honeycomb", "Every app in rows, sized to fit the screen."),
}

/** How one disk gives way to the next. */
enum class DiskTurn(val title: String) { Roll("Roll up, then roll out"), Slide("Slide past") }

/** The choices about All apps and open folders. Sizes of padding are in dp. */
data class DiskLook(
    val view: AppsView = AppsView.Disks,
    /** How many rings a disk has at most before the rest go on another. */
    val rings: Int = 3,
    val size: Float = 1f,
    /** The smallest a hexagon may get, as its radius in dp. Disks that don't fit then are dragged around. */
    val least: Float = 20f,
    /** How far slices are apart, as a share of a hexagon. */
    val gap: Float = .35f,
    /** Whether slices have a name and a color behind them, and apps a name. */
    val labels: Boolean = true, val tint: Boolean = true, val names: Boolean = false,
    val sides: Float = 6f, val top: Float = 0f, val bottom: Float = 0f,
    val turn: DiskTurn = DiskTurn.Roll,
    /** How long rolling up takes at most, in milliseconds. */
    val back: Float = 320f,
    /** Whether it starts close to the middle and how long backing away takes. */
    val zoom: Boolean = false, val zoomTime: Float = 1_200f,
    /** What the middle hexagon does and shows. See [Deed.id]. */
    val hub: Boolean = true, val hubTap: String = "home", val hubHold: String = "settings", val hubIcon: String = "home",
    val folderSize: Float = 1f,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "disk.view" to view.name, "disk.rings" to rings.toFloat(), "disk.size" to size, "disk.least" to least, "disk.gap" to gap, "disk.labels" to labels, "disk.tint" to tint, "disk.names" to names, "disk.sides" to sides, "disk.top" to top, "disk.bottom" to bottom,
        "disk.turn" to turn.name, "disk.back" to back, "disk.zoom" to zoom, "disk.zoomTime" to zoomTime, "disk.hub" to hub, "disk.hubTap" to hubTap, "disk.hubHold" to hubHold, "disk.hubIcon" to hubIcon, "disk.folderSize" to folderSize,
    )

    companion object {
        val RINGS = 1f..6f
        val SIZE = .5f..1.6f
        val LEAST = 12f..44f
        val GAP = 0f..1.2f
        val PAD = 0f..160f
        val BACK = 0f..1_200f
        val ZOOM = 300f..5_000f

        fun read(map: Map<String, *>) = DiskLook().let { base ->
            fun yes(key: String, usual: Boolean) = map["disk.$key"] as? Boolean ?: usual
            fun number(key: String, usual: Float, range: ClosedFloatingPointRange<Float>) = (map["disk.$key"] as? Number)?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(range) ?: usual
            fun text(key: String, usual: String) = map["disk.$key"] as? String ?: usual
            DiskLook(
                AppsView.entries.find { it.name == map["disk.view"] } ?: base.view, number("rings", base.rings.toFloat(), RINGS).toInt(), number("size", base.size, SIZE), number("least", base.least, LEAST), number("gap", base.gap, GAP),
                yes("labels", base.labels), yes("tint", base.tint), yes("names", base.names), number("sides", base.sides, PAD), number("top", base.top, PAD), number("bottom", base.bottom, PAD),
                DiskTurn.entries.find { it.name == map["disk.turn"] } ?: base.turn, number("back", base.back, BACK), yes("zoom", base.zoom), number("zoomTime", base.zoomTime, ZOOM),
                yes("hub", base.hub), text("hubTap", base.hubTap), text("hubHold", base.hubHold), text("hubIcon", base.hubIcon), number("folderSize", base.folderSize, SIZE),
            )
        }
    }
}

/** The middle hexagon of Projects, apart from that of All apps. */
data class HubLook(
    val show: Boolean = true,
    /** What it does, see [Deed.id]. */
    val tap: String = "home", val hold: String = "settings",
    /** The key of a drawing, or "app:" and the key of an app whose icon it has. */
    val icon: String = "home",
    /** Null for the one that the middle of All apps has. */
    val color: Blend? = null, val size: Float = 1f,
    /** What is written on it, if anything. */
    val label: String = "",
) {
    /** The key of the app whose icon it has. */
    val face get() = icon.takeIf { it.startsWith("app:") }?.drop(4)

    fun toMap(): Map<String, Any?> = mapOf("projectHub.show" to show, "projectHub.tap" to tap, "projectHub.hold" to hold, "projectHub.icon" to icon, "projectHub.color" to color?.toString(), "projectHub.size" to size, "projectHub.label" to label.ifEmpty { null })

    companion object {
        val SIZE = .5f..1.15f

        /** Before it had settings of its own it was like the one of All apps, so it starts out like [disk] says. */
        fun read(map: Map<String, *>, disk: DiskLook) = HubLook(
            map["projectHub.show"] as? Boolean ?: disk.hub, map["projectHub.tap"] as? String ?: disk.hubTap, map["projectHub.hold"] as? String ?: disk.hubHold, map["projectHub.icon"] as? String ?: disk.hubIcon,
            Blend.read(map["projectHub.color"] as? String), (map["projectHub.size"] as? Number)?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(SIZE) ?: 1f, (map["projectHub.label"] as? String).orEmpty().take(20),
        )
    }
}

/** One hexagon of a disk. [slice] is the number of its [Slice], or -1. */
data class Seat(val key: String, val cell: Cell, val slice: Int = -1)

/** A part of a pie. [clock] is the direction it lies in, in degrees clockwise from the top, and [color] what it is about, if that is a color. */
data class Slice(val title: String, val clock: Float, val color: Int? = null)

/** Hexagons around a middle one. */
data class Disk(val title: String, val seats: List<Seat>, val slices: List<Slice> = emptyList()) {
    val rings: Int = seats.maxOfOrNull { it.cell.ring } ?: 1
}

/** Apps that belong together. */
data class Group(val title: String, val keys: List<String>, val color: Int? = null)

/** How many hexagons [rings] hold around the middle one. */
fun roomIn(rings: Int) = 3 * rings * (rings + 1)

/** The fewest rings that hold [count]. */
fun ringsFor(count: Int): Int = generateSequence(1) { it + 1 }.first { roomIn(it) >= count }

/** The places of one ring, clockwise from the top. */
fun ring(number: Int): List<Cell> = if (number == 0) listOf(Cell(0, 0)) else Cell.all(number + 1).filter { it.ring == number }.sortedBy { clockOf(it.center) }

/** Fills a disk from the inside out, clockwise. */
fun spiral(title: String, keys: List<String>): Disk = Disk(title, generateSequence(1) { it + 1 }.flatMap(::ring).zip(keys.asSequence()) { cell, key -> Seat(key, cell) }.toList())

/** A disk cut into one slice for each group, each as large as its group. */
fun pie(title: String, groups: List<Group>): Disk {
    val full = groups.filter { it.keys.isNotEmpty() }
    if (full.size < 2) return spiral(title, full.flatMap { it.keys })
    val count = full.sumOf { it.keys.size }
    val rings = ringsFor(count)
    // Every ring but the last is full, and that one's hexagons are spread around it, so that there are no holes.
    val rim = ring(rings)
    val left = count - roomIn(rings - 1)
    val cells = ((1 until rings).flatMap(::ring) + List(left) { rim[it * rim.size / left] }).sortedWith(compareBy({ clockOf(it.center) }, { it.ring }))
    val seats = ArrayList<Seat>(count)
    val slices = ArrayList<Slice>(full.size)
    var from = 0
    full.forEachIndexed { i, group ->
        val own = cells.subList(from, from + group.keys.size)
        from += own.size
        // A slice reads from its tip outward.
        own.sortedWith(compareBy({ it.ring }, { clockOf(it.center) })).forEachIndexed { n, cell -> seats += Seat(group.keys[n], cell, i) }
        slices += Slice(group.title, (clockOf(own.first().center) + clockOf(own.last().center)) / 2, group.color)
    }
    return Disk(title, seats, slices)
}

/** The letter an app is sorted under. */
fun letterOf(label: String): String = label.trim().firstOrNull()?.uppercaseChar()?.let { if (it.isLetter()) it.toString() else "#" } ?: "#"

private fun span(first: String, last: String) = if (first == last) first else "$first–$last"

/** Joins neighboring letters until each group has at least [least], so that no slice gets too thin to read. */
fun joinLetters(letters: List<Group>, least: Int): List<Group> {
    val made = ArrayList<Group>()
    for (one in letters) {
        val last = made.lastOrNull()
        if (last != null && last.keys.size < least) made[made.lastIndex] = Group(span(last.title.substringBefore('–'), one.title), last.keys + one.keys) else made += one
    }
    // Too few at the end join the ones before them.
    if (made.size > 1 && made.last().keys.size < least) made.removeAt(made.lastIndex).let { rest -> made[made.lastIndex] = made.last().let { Group(span(it.title.substringBefore('–'), rest.title.substringAfterLast('–')), it.keys + rest.keys) } }
    return made
}

private val shadeColors = mapOf(
    Shade.White to 0xFFF2F4F6, Shade.Gray to 0xFF8A939D, Shade.Black to 0xFF3A4048, Shade.Red to 0xFFE5574B, Shade.Orange to 0xFFF08A3C, Shade.Yellow to 0xFFF2C84B,
    Shade.Green to 0xFF3DBB6C, Shade.Teal to 0xFF35B5B0, Shade.Blue to 0xFF3E8EF0, Shade.Purple to 0xFF8B5CF0, Shade.Pink to 0xFFEA6BAE,
).mapValues { it.value.toInt() }

/** Apps by letter, genre or color. [apps] come in alphabetical order. */
fun groupsOf(apps: List<AppEntry>, sort: AppSort, genre: (AppEntry) -> Genre): List<Group> = when (sort) {
    AppSort.Name -> apps.groupBy { letterOf(it.label) }.toSortedMap().map { (letter, all) -> Group(letter, all.map { it.key }) }
    AppSort.Genre -> apps.groupBy(genre).toSortedMap().map { (genre, all) -> Group(genre.title, all.map { it.key }) }
    AppSort.Color -> arrange(apps, sort, genre).flatMap { it.second }.groupBy { it.icon?.shade ?: Shade.Gray }.toSortedMap().map { (shade, all) -> Group(shade.name, all.map { it.key }, shadeColors[shade]) }
}

/** Puts groups on disks of at most [rings] rings: letters as slices that share disks, and every genre and color on a disk of its own. */
fun disksOf(groups: List<Group>, sort: AppSort, rings: Int): List<Disk> {
    val room = roomIn(rings)
    if (sort != AppSort.Name) return groups.flatMap { group ->
        val parts = group.keys.chunked(room)
        parts.mapIndexed { i, keys -> spiral(if (parts.size == 1) group.title else "${group.title}, ${i + 1} of ${parts.size}", keys) }
    }
    val pages = ArrayList<List<Group>>()
    var page = emptyList<Group>()
    // A letter stays together unless it alone is more than a disk holds.
    for (letter in groups.flatMap { group -> group.keys.chunked(room).map { group.copy(keys = it) } }) {
        if (page.isNotEmpty() && page.sumOf { it.keys.size } + letter.keys.size > room) { pages += page; page = emptyList() }
        page = page + letter
    }
    if (page.isNotEmpty()) pages += page
    return pages.map { letters -> pie(span(letters.first().title, letters.last().title), joinLetters(letters, maxOf(2, letters.sumOf { it.keys.size } / 9))) }
}

/** Everything on one disk. */
fun pieOf(groups: List<Group>, sort: AppSort): Disk = pie("", if (sort == AppSort.Name) joinLetters(groups, maxOf(3, groups.sumOf { it.keys.size } / 12)) else groups)

/** What is behind a slice: the color it is about, or one of the theme's in turn. */
fun Slice.ground(number: Int, of: Int, theme: Blend): Color = color?.let(::Color) ?: run {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(theme.first, it) }
    Color.hsv((hsv[0] + 360f * number / of) % 360, if (hsv[1] < .1f) .45f else hsv[1].coerceIn(.45f, .85f), .9f)
}

/** How far a slice is moved away from the middle, in units of the cell radius. */
fun Disk.shift(slice: Int, gap: Float): Offset = slices.getOrNull(slice)?.takeIf { slices.size > 1 }?.let { (it.clock * Math.PI / 180).let { a -> Offset((kotlin.math.sin(a) * gap).toFloat(), (-kotlin.math.cos(a) * gap).toFloat()) } } ?: Offset.Zero
