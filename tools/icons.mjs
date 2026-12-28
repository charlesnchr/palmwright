// Turn some of Lucide's icons into Kotlin.  node tools/icons.mjs LUCIDE_FOLDER > app/src/main/java/app/palmwright/ui/Icons.kt
import { createRequire } from "node:module"
import { resolve } from "node:path"
const all = createRequire(import.meta.url)(resolve(process.argv[2], "dist/cjs/lucide.js"))
const names = `arrow-left arrow-up arrow-down chevron-right chevron-down chevron-up plus x check square search settings ellipsis-vertical terminal folder folder-open folder-plus folder-git-2 file file-text file-code file-plus-2 file-diff pencil square-pen trash-2 archive archive-restore copy globe link list-todo brain sparkles bot cpu smartphone server wifi-off circle circle-check circle-dot circle-alert circle-x triangle-alert circle-help shield-check shield-alert zap map git-branch git-commit-horizontal rotate-ccw refresh-cw share-2 download external-link wrench package eye sun moon sun-moon key-round hammer layers text-cursor-input at-sign paperclip corner-down-left info scissors gauge message-square`.split(/\s+/)
const n = (v) => Number(v)
const path = ([tag, a]) => {
  if (tag === "path") return a.d
  if (tag === "circle" || tag === "ellipse") { const x = n(a.cx), y = n(a.cy), rx = n(a.r ?? a.rx), ry = n(a.r ?? a.ry); return `M${x - rx} ${y}a${rx} ${ry} 0 1 0 ${2 * rx} 0a${rx} ${ry} 0 1 0 ${-2 * rx} 0z` }
  if (tag === "line") return `M${a.x1} ${a.y1}L${a.x2} ${a.y2}`
  if (tag === "rect") { const x = n(a.x), y = n(a.y), w = n(a.width), h = n(a.height), r = n(a.rx ?? a.ry ?? 0); return r ? `M${x + r} ${y}h${w - 2 * r}a${r} ${r} 0 0 1 ${r} ${r}v${h - 2 * r}a${r} ${r} 0 0 1 ${-r} ${r}h${2 * r - w}a${r} ${r} 0 0 1 ${-r} ${-r}v${2 * r - h}a${r} ${r} 0 0 1 ${r} ${-r}z` : `M${x} ${y}h${w}v${h}h${-w}z` }
  if (tag === "polyline" || tag === "polygon") return "M" + a.points.trim().split(/\s+/).join("L") + (tag === "polygon" ? "z" : "")
  throw new Error(tag)
}
console.log(`// Made by tools/icons.mjs from Lucide (ISC licence, licences/lucide.txt). Do not edit.
package app.palmwright.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun icon(name: String, vararg paths: String) = lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (p in paths) addPath(addPathNodes(p), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()
}

object Icons {`)
for (const name of names) {
  const id = name.split("-").map((w) => w[0].toUpperCase() + w.slice(1)).join("")
  if (!all[id]) throw new Error(`No icon ${id}`)
  console.log(`    val ${id} by icon("${name}", ${all[id].map((e) => `"${path(e)}"`).join(", ")})`)
}
console.log("}")
