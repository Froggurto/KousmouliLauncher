package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as Rgb
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.core.graphics.PathParser
import org.w3c.dom.Element
import org.w3c.dom.Node
import javax.xml.parsers.DocumentBuilderFactory

/** An icon in a repository. [id] changes when its picture does. */
class FoundIcon(val id: String, val bitmap: Bitmap, val from: String)

/** Where an icon may be, the likeliest first: the Android app's, other apps', a website's, and logos in the README. Returns null for a place that has none. */
class IconFinder(private val github: GitHub, private val repo: String) {
    private val files by lazy { github.files(repo).filter { file -> skipped.none { it in "/${file.path.lowercase()}" } } }
    private val read = HashMap<String, ByteArray>()
    private fun bytes(file: RepoFile) = read.getOrPut(file.id) { github.file(repo, file) }
    private fun text(file: RepoFile) = bytes(file).decodeToString()

    fun find(most: Int): List<FoundIcon> {
        val found = LinkedHashMap<String, FoundIcon>()
        for (place in places(most > 1)) {
            if (found.size >= most) break
            place()?.let { if (it.bitmap.width >= 16 && it.bitmap.height >= 16) found.putIfAbsent(it.id, it) }
        }
        return found.values.toList()
    }

    private fun places(all: Boolean) = sequence<() -> FoundIcon?> {
        // An app's own manifest says what its icon is called.
        val manifests = files.filter { it.path.endsWith("src/main/AndroidManifest.xml") || it.path == "AndroidManifest.xml" }
            .sortedWith(compareBy({ "app" !in it.path.split('/') }, { it.path.length })).take(3)
        for (manifest in manifests) {
            val name = Regex("""android:icon\s*=\s*"@(?:mipmap|drawable)/([\w.]+)"""").find(text(manifest))?.groupValues?.get(1) ?: continue
            val res = manifest.path.removeSuffix("AndroidManifest.xml") + "res/"
            yieldAll(android(res, name))
        }
        if (manifests.isEmpty()) files.firstOrNull { Regex("res/mipmap[^/]*/ic_launcher\\.\\w+$").containsMatchIn(it.path) }?.let { yieldAll(android(it.path.substringBeforeLast("res/") + "res/", "ic_launcher")) }

        fun pictures(pattern: String) = files.filter { it.size in 1..LARGEST && Regex("(?:^|/)$pattern\\.(?:png|webp|jpe?g|ico)$", RegexOption.IGNORE_CASE).containsMatchIn(it.path) }
        suspend fun SequenceScope<() -> FoundIcon?>.one(list: List<RepoFile>) { for (file in list) yield { picture(file) } }
        /** The one with the most pixels is the largest file, near enough. */
        fun best(list: List<RepoFile>, count: Int = 1) = list.sortedWith(compareBy({ it.path.count { c -> c == '/' } / 3 }, { -it.size })).take(count)
        one(best(pictures("""(?:fastlane|metadata)/.*icon""")))
        one(best(pictures("""[^/]*\.appiconset/[^/]*""")))
        one(best(pictures("""(?:build|src-tauri/icons|resources|assets)/icon""")))
        one(best(pictures("""(?:app[-_ ]?icon|game[-_ ]?icon|launcher[-_ ]?icon)[^/]*""")))

        one(best(pictures("""(?:apple-touch-icon|android-chrome|maskable[-_]?icon|icon[-_]?\d{3}(?:x\d+)?|pwa[-_]\d+)[^/]*""")))
        one(best(pictures("""favicon[^/]*""")))
        one(best(pictures("icon"), if (all) 2 else 1))

        // Pictures the README shows, by what they are called. The rest may be screenshots, so those are only offered.
        val readme = files.filter { Regex("(?:\\.github/|docs/)?readme(?:\\.\\w+)?", RegexOption.IGNORE_CASE).matches(it.path) }.minByOrNull { it.path.length }
        val shown = readme?.takeIf { it.size < 400_000 }?.let { readmePictures(text(it), it.path.substringBeforeLast('/', ""), repo) }.orEmpty().mapNotNull { path -> files.find { it.path == path && it.size in 1..LARGEST } }
        val (logos, others) = shown.partition { Regex("logo|icon", RegexOption.IGNORE_CASE).containsMatchIn(it.path.substringAfterLast('/')) }
        one(logos)
        one(best(pictures("""[^/]*logo[^/]*"""), if (all) 3 else 1))
        if (all) one(others.take(3))
    }

    private fun picture(file: RepoFile): FoundIcon? = runCatchingPicture { readBitmap(bytes(file), 512) }?.let { FoundIcon(file.id.take(10), it, file.path) }

    // Android icons

    private fun android(res: String, name: String): List<() -> FoundIcon?> {
        val art = Resources(res)
        return listOf(
            { art.adaptive(name) },
            { files.find { it.path == res.removeSuffix("res/") + "$name-playstore.png" && it.size <= LARGEST }?.let(::picture) },
            { art.find(name, listOf("mipmap", "drawable"), drawn = false)?.let(::picture) ?: art.single(name) },
        )
    }

    /** Draws what an app's resource folder [res] holds, as far as icons need it. */
    private inner class Resources(private val res: String) {
        private val own = files.filter { it.path.startsWith(res) }
        private val used = LinkedHashSet<String>()

        private val colors by lazy {
            own.filter { Regex("values/[^/]*\\.xml").matches(it.path.removePrefix(res)) && it.size < 200_000 && ("color" in it.path || "ic_launcher" in it.path) }.take(4)
                .flatMap { file -> xml(file)?.all("color").orEmpty().map { it.getAttribute("name") to it.textContent.trim() } }.toMap()
        }

        fun find(name: String, kinds: List<String>, drawn: Boolean? = null): RepoFile? = own.filter { file ->
            val (folder, called) = file.path.removePrefix(res).split('/').let { if (it.size == 2) it[0] to it[1] else return@filter false }
            folder.substringBefore('-') in kinds && "night" !in folder && called.substringBefore('.') == name && file.size in 1..LARGEST &&
                if (called.endsWith(".xml")) drawn != false else drawn != true && Regex(".*\\.(png|webp|jpe?g)").matches(called)
        }.maxByOrNull { file -> file.path.removePrefix(res).substringBefore('/').let { folder -> sharp.indexOfFirst { it in folder } } }

        private fun xml(file: RepoFile): Element? = runCatching {
            val text = text(file)
            require("<!DOCTYPE" !in text && "<!ENTITY" !in text)
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(text.trim().removePrefix("\uFEFF").byteInputStream()).documentElement
        }.getOrNull()

        private fun finish(name: String, draw: (Canvas) -> Boolean, side: Int = SIDE): FoundIcon? {
            val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            return if (runCatchingPicture { draw(Canvas(bitmap)) } == true) FoundIcon(used.joinToString("") { it.take(10) }.hashCode().toUInt().toString(16) + name.length, bitmap, res + name) else null
        }

        /** The icon in two layers that newer phones cut to shape. Only the middle two thirds ever show. */
        fun adaptive(name: String): FoundIcon? {
            val file = find(name, listOf("mipmap", "drawable"), drawn = true) ?: return null
            val root = xml(file)?.takeIf { it.tagName == "adaptive-icon" } ?: return null
            used += file.id
            return finish(name, { canvas ->
                val edge = SIDE / 4f
                val box = RectF(-edge, -edge, SIDE + edge, SIDE + edge)
                root.child("background")?.let { layer(canvas, it, box, 0) }
                root.child("foreground")?.let { layer(canvas, it, box, 0) } == true
            })
        }

        /** An icon that is one drawing. */
        fun single(name: String): FoundIcon? = finish(name, { draw(it, "@drawable/$name", RectF(0f, 0f, SIDE.toFloat(), SIDE.toFloat()), 0) || draw(it, "@mipmap/$name", RectF(0f, 0f, SIDE.toFloat(), SIDE.toFloat()), 0) })

        private fun layer(canvas: Canvas, of: Element, box: RectF, deep: Int): Boolean {
            val inset = RectF(box.left + part(of, "insetLeft", box.width()), box.top + part(of, "insetTop", box.height()), box.right - part(of, "insetRight", box.width()), box.bottom - part(of, "insetBottom", box.height()))
            val to = of.at("drawable").ifEmpty { of.at("src") }
            return if (to.isNotEmpty()) draw(canvas, to, inset, deep + 1) else of.children().firstOrNull()?.let { (if (it.tagName == "aapt:attr") it.children().firstOrNull() else it) }?.let { shape(canvas, it, inset, deep + 1) } == true
        }

        /** An inset, in parts of the whole or in dp of the 108 an icon has. */
        private fun part(of: Element, name: String, size: Float): Float {
            val text = of.at(name).ifEmpty { of.at("inset") }
            return (number(text) ?: 0f) * size / if ('%' in text) 100f else 108f
        }

        private fun draw(canvas: Canvas, to: String, box: RectF, deep: Int): Boolean {
            if (deep > 8) return false
            color(to)?.let { canvas.drawRect(box, Paint().apply { color = it }); return true }
            val file = find(to.substringAfterLast('/'), listOf(to.substringAfter('@').substringBefore('/'))) ?: return false
            used += file.id
            if (file.path.endsWith(".xml")) return xml(file)?.let { shape(canvas, it, box, deep) } == true
            val picture = readBitmap(bytes(file), 512) ?: return false
            canvas.drawBitmap(picture, null, box, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            return true
        }

        private fun shape(canvas: Canvas, root: Element, box: RectF, deep: Int): Boolean = when (root.tagName) {
            "vector" -> vector(canvas, root, box)
            "layer-list" -> root.children().map { layer(canvas, it, box, deep) }.any { it }
            "inset", "bitmap" -> layer(canvas, root, box, deep)
            "color" -> color(root.at("color"))?.let { canvas.drawRect(box, Paint().apply { color = it }); true } == true
            "shape" -> Paint(Paint.ANTI_ALIAS_FLAG).let { paint ->
                root.child("solid")?.let { color(it.at("color")) }?.let { paint.color = it }
                root.child("gradient")?.let { paint.shader = gradient(it, box) }
                if (root.child("solid") == null && paint.shader == null) false
                else { if (root.at("shape") == "oval") canvas.drawOval(box, paint) else canvas.drawRect(box, paint); true }
            }
            else -> false
        }

        private fun vector(canvas: Canvas, root: Element, box: RectF): Boolean {
            val wide = number(root.at("viewportWidth"))?.takeIf { it > 0 } ?: return false
            val high = number(root.at("viewportHeight"))?.takeIf { it > 0 } ?: return false
            val layered = canvas.saveLayerAlpha(box, ((number(root.at("alpha")) ?: 1f) * 255).toInt().coerceIn(0, 255))
            canvas.clipRect(box)
            canvas.translate(box.left, box.top)
            canvas.scale(box.width() / wide, box.height() / high)
            val drew = group(canvas, root)
            canvas.restoreToCount(layered)
            return drew
        }

        private fun group(canvas: Canvas, of: Element): Boolean {
            var drew = false
            val before = canvas.save()
            for (one in of.children()) when (one.tagName) {
                "clip-path" -> outline(one)?.let { canvas.clipPath(it) }
                "group" -> {
                    fun n(name: String, usual: Float = 0f) = number(one.at(name)) ?: usual
                    val saved = canvas.save()
                    canvas.concat(Matrix().apply {
                        postTranslate(-n("pivotX"), -n("pivotY"))
                        postScale(n("scaleX", 1f), n("scaleY", 1f))
                        postRotate(n("rotation"))
                        postTranslate(n("translateX") + n("pivotX"), n("translateY") + n("pivotY"))
                    })
                    drew = group(canvas, one) || drew
                    canvas.restoreToCount(saved)
                }
                "path" -> {
                    val path = outline(one) ?: continue
                    if (one.at("fillType") == "evenOdd") path.fillType = Path.FillType.EVEN_ODD
                    for (kind in listOf("fill", "stroke")) {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                        val blend = one.children().find { it.tagName == "aapt:attr" && it.getAttribute("name") == "android:${kind}Color" }?.child("gradient")
                        if (blend != null) paint.shader = gradient(blend, null) ?: continue
                        else paint.color = color(one.at("${kind}Color")) ?: continue
                        paint.alpha = (paint.alpha * (number(one.at("${kind}Alpha")) ?: 1f)).toInt().coerceIn(0, 255)
                        if (kind == "stroke") {
                            paint.style = Paint.Style.STROKE
                            paint.strokeWidth = number(one.at("strokeWidth"))?.takeIf { it > 0 } ?: continue
                            paint.strokeCap = when (one.at("strokeLineCap")) { "round" -> Paint.Cap.ROUND; "square" -> Paint.Cap.SQUARE; else -> Paint.Cap.BUTT }
                            paint.strokeJoin = when (one.at("strokeLineJoin")) { "round" -> Paint.Join.ROUND; "bevel" -> Paint.Join.BEVEL; else -> Paint.Join.MITER }
                        }
                        canvas.drawPath(path, paint)
                        drew = true
                    }
                }
            }
            canvas.restoreToCount(before)
            return drew
        }

        private fun outline(of: Element): Path? = of.at("pathData").takeIf { it.isNotBlank() && !it.startsWith("@") }?.let { runCatching { PathParser.createPathFromPathData(it) }.getOrNull() }

        /** A gradient in the drawing's own units, or with a [box] one of a plain shape that fills it. */
        private fun gradient(of: Element, box: RectF?): Shader? {
            val items = of.children().filter { it.tagName == "item" }.mapNotNull { item -> color(item.at("color"))?.let { (number(item.at("offset")) ?: 0f) to it } }.sortedBy { it.first }
            val stops = if (items.size > 1) items else {
                val ends = listOf(0f to color(of.at("startColor")), .5f to color(of.at("centerColor")), 1f to color(of.at("endColor"))).mapNotNull { (at, c) -> c?.let { at to it } }
                if (ends.isEmpty()) return null else if (ends.size == 1) listOf(0f to ends[0].second, 1f to ends[0].second) else ends
            }
            val colors = stops.map { it.second }.toIntArray()
            val places = stops.map { it.first }.toFloatArray()
            fun n(name: String) = number(of.at(name)) ?: 0f
            val tile = when (of.at("tileMode")) { "repeat" -> Shader.TileMode.REPEAT; "mirror" -> Shader.TileMode.MIRROR; else -> Shader.TileMode.CLAMP }
            if (box != null) {
                if (of.at("type") == "radial") return RadialGradient(box.centerX(), box.centerY(), box.width() / 2, colors, places, tile)
                val turn = Math.toRadians(n("angle").toDouble())
                val (x, y) = (kotlin.math.cos(turn) * box.width() / 2).toFloat() to (-kotlin.math.sin(turn) * box.height() / 2).toFloat()
                return LinearGradient(box.centerX() - x, box.centerY() - y, box.centerX() + x, box.centerY() + y, colors, places, tile)
            }
            return when (of.at("type")) {
                "radial" -> n("gradientRadius").takeIf { it > 0 }?.let { RadialGradient(n("centerX"), n("centerY"), it, colors, places, tile) }
                "sweep" -> SweepGradient(n("centerX"), n("centerY"), colors, places)
                else -> LinearGradient(n("startX"), n("startY"), n("endX"), n("endY"), colors, places, tile)
            }
        }

        private fun color(text: String, deep: Int = 0): Int? = when {
            text.startsWith("#") -> hex(text.drop(1))
            text == "@android:color/white" -> Rgb.WHITE
            text == "@android:color/black" -> Rgb.BLACK
            text == "@android:color/transparent" -> Rgb.TRANSPARENT
            text.startsWith("@color/") && deep < 5 -> colors[text.removePrefix("@color/")]?.let { color(it, deep + 1) }
            else -> null
        }
    }

    private companion object {
        const val SIDE = 432
        const val LARGEST = 5_000_000
        val skipped = listOf("/node_modules/", "/build/generated/", "/build/intermediates/", "/androidtest/", "/library/packagecache/", "/vendor/", "/third_party/")
        /** Folders by how sharp what they hold is. Drawings are the sharpest. */
        val sharp = listOf("ldpi", "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi", "v24", "v26", "anydpi")

        fun hex(text: String): Int? {
            val full = if (text.length <= 4) text.map { "$it$it" }.joinToString("") else text
            return full.toLongOrNull(16)?.let { if (full.length == 6) (it or 0xFF000000).toInt() else if (full.length == 8) it.toInt() else null }
        }

        fun number(text: String): Float? = Regex("-?[\\d.]+(?:[eE]-?\\d+)?").find(text)?.value?.toFloatOrNull()
        fun Element.at(name: String): String = getAttribute("android:$name")
        fun Element.children(): List<Element> = (0 until childNodes.length).map(childNodes::item).filter { it.nodeType == Node.ELEMENT_NODE }.map { it as Element }
        fun Element.child(name: String) = children().find { it.tagName == name }
        fun Element.all(name: String) = getElementsByTagName(name).let { found -> (0 until found.length).map { found.item(it) as Element } }

        /** A broken or huge picture counts as none, but a lost connection doesn't. */
        fun <T> runCatchingPicture(make: () -> T?): T? = try { make() } catch (e: java.io.IOException) { throw e } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null }
    }
}

/** The files in [repo] that its README, which lies in [folder], shows as pictures. Those from elsewhere, such as badges, are left out. */
fun readmePictures(text: String, folder: String, repo: String): List<String> {
    val links = Regex("""!\[[^\]]*]\(\s*<?([^)\s>]+)|<img\b[^>]*?\bsrc\s*=\s*["']([^"']+)""", RegexOption.IGNORE_CASE).findAll(text).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }
    return links.mapNotNull { link ->
        val plain = link.substringBefore('?').substringBefore('#')
        val path = when {
            "://" in plain || plain.startsWith("//") -> Regex("""//(?:raw\.githubusercontent\.com/$repoPart/(?:refs/heads/)?[^/]+|github\.com/$repoPart/(?:blob|raw)/[^/]+)/(.+)""".replace(repoPart, Regex.escape(repo)), RegexOption.IGNORE_CASE).find(plain)?.groupValues?.get(1)
            plain.startsWith("/") -> plain.drop(1)
            else -> if (folder.isEmpty()) plain else "$folder/$plain"
        } ?: return@mapNotNull null
        val parts = ArrayList<String>()
        for (part in android.net.Uri.decode(path).split('/')) when (part) { "", "." -> Unit; ".." -> parts.removeLastOrNull(); else -> parts += part }
        parts.joinToString("/")
    }.distinct().toList()
}

private const val repoPart = "REPO"
