package me.khanamir.lifeos.games

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import me.khanamir.lifeos.theme.Theme

/**
 * Pixel art for the 8-bit games. A sprite is rows of characters; each character maps to a colour in the palette,
 * '.' is transparent. Drawn without filtering so pixels stay crisp at any scale.
 */
class Sprite(rows: List<String>, pal: Map<Char, Int>) {
    val w = rows.maxOf { it.length }; val h = rows.size
    val bmp: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val px = IntArray(w * h)
        rows.forEachIndexed { y, r -> for (x in 0 until w) { val ch = r.getOrElse(x) { '.' }; px[y * w + x] = if (ch == '.' || ch == ' ') 0 else pal[ch] ?: 0xFFFF00FF.toInt() } }
        b.setPixels(px, 0, w, 0, 0, w, h)
    }
    companion object {
        val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
        private val dst = RectF()
        /** Draws at virtual pixel (x, y) with scale s, optionally mirrored. */
        fun draw(c: Canvas, sp: Sprite, x: Float, y: Float, s: Float, flip: Boolean = false, alpha: Int = 255) {
            paint.alpha = alpha
            if (!flip) { dst.set(x * s, y * s, (x + sp.w) * s, (y + sp.h) * s); c.drawBitmap(sp.bmp, null, dst, paint) }
            else { c.save(); c.scale(-1f, 1f, (x + sp.w / 2f) * s, 0f); dst.set(x * s, y * s, (x + sp.w) * s, (y + sp.h) * s); c.drawBitmap(sp.bmp, null, dst, paint); c.restore() }
            paint.alpha = 255
        }
    }
}

/** Colours shared by the 8-bit games. */
object Px {
    const val K = 0xFF1B1B2F.toInt()   // outline
    const val W = 0xFFF4F4F8.toInt()
    val base = mapOf(
        'k' to K, 'w' to W, 'y' to 0xFFFFD23F.toInt(), 'o' to 0xFFFF9F1C.toInt(), 'r' to 0xFFE84855.toInt(), 'R' to 0xFF9E2A36.toInt(),
        'b' to 0xFF3D7BF7.toInt(), 'd' to 0xFF2A57B8.toInt(), 'c' to 0xFF7FF0FF.toInt(), 'g' to 0xFF9AA3B5.toInt(), 'G' to 0xFF5D6475.toInt(),
        'l' to 0xFF6BCB4B.toInt(), 'L' to 0xFF3E8E2E.toInt(), 'n' to 0xFFA0673A.toInt(), 'N' to 0xFF6E4424.toInt(), 'p' to 0xFFB06CF0.toInt(),
        'P' to 0xFF6E3CB0.toInt(), 's' to 0xFFF7C6A3.toInt(), 'm' to 0xFF2E8B8B.toInt(), 'e' to 0xFF41A6F5.toInt(), 'E' to 0xFF1E5FA8.toInt(),
        'h' to 0xFFCFD5E0.toInt(), 'x' to 0xFF8B8F99.toInt(), 'X' to 0xFF4A4E58.toInt(), 'f' to 0xFFFF5D8F.toInt(),
    )
    fun sp(vararg rows: String) = Sprite(rows.toList(), base)

    // ---- Pip, the little explorer robot (12×16) ----
    val pipIdle = sp(
        ".....yy.....", ".....kk.....", "...kkkkkk...", "..kbbbbbbk..", "..kbcccckb..", "..kbckckcbk.",
        "..kbbbbbbk..", "...kkkkkk...", "..kdbbbbdk..", ".kbkbbbbkbk.", ".kbkbbbbkbk.", "..kkdddkkk..",
        "...kdkkdk...", "...kdk.kdk..", "..kggk.kggk.", "..kkkk.kkkk.")
    val pipWalk1 = sp(
        ".....yy.....", ".....kk.....", "...kkkkkk...", "..kbbbbbbk..", "..kbcccckb..", "..kbckckcbk.",
        "..kbbbbbbk..", "...kkkkkk...", "..kdbbbbdk..", ".kbkbbbbkbk.", "..kkbbbbkk..", "..kkdddkkk..",
        "..kdk..kdk..", ".kdk....kdk.", "kggk....kggk", "kkkk....kkkk")
    val pipWalk2 = sp(
        ".....yy.....", ".....kk.....", "...kkkkkk...", "..kbbbbbbk..", "..kbcccckb..", "..kbckckcbk.",
        "..kbbbbbbk..", "...kkkkkk...", "..kdbbbbdk..", ".kbkbbbbkbk.", ".kbkbbbbkbk.", "..kkdddkkk..",
        "....kddk....", "....kddk....", "...kggggk...", "...kkkkkk...")
    val pipJump = sp(
        ".....yy.....", ".....kk.....", "k..kkkkkk..k", "kkkbbbbbbkkk", ".kkbcccckbk.", "..kbckckcbk.",
        "..kbbbbbbk..", "...kkkkkk...", "..kdbbbbdk..", "..kbbbbbbk..", "..kkdddkkk..", "..kdk..kdk..",
        ".kdk....kdk.", ".kgk....kgk.", ".kkk....kkk.", "............")

    // ---- Run & Gun soldier, Rook (12×16) ----
    val rookRun1 = sp(
        "...kkkkk....", "..kRRRRRk...", "..kRssssk...", "..ksskskk...", "..kssssk....", "...kkkk.....",
        "..klllllkkkk", ".kllllllggxk", ".klklllkkkk.", ".kskllllk...", "..kkNNNNk...", "..kNNkNNk...",
        ".kNNk.kNk...", ".kNk...kNk..", "kXXk...kXXk.", "kkkk...kkkk.")
    val rookRun2 = sp(
        "...kkkkk....", "..kRRRRRk...", "..kRssssk...", "..ksskskk...", "..kssssk....", "...kkkk.....",
        "..klllllkkkk", ".kllllllggxk", ".klklllkkkk.", ".kskllllk...", "..kkNNNNk...", "...kNNNk....",
        "...kNNk.....", "...kNNNk....", "..kXXXXk....", "..kkkkkk....")
    val rookJump = sp(
        "...kkkkk....", "..kRRRRRk...", "..kRssssk...", "..ksskskk...", "..kssssk....", "...kkkk.....",
        "..klllllkkkk", ".kllllllggxk", ".klklllkkkk.", ".kskllllk...", "..kkNNNNk...", ".kNNkkNNk...",
        "kNNk..kNNk..", "kXk....kXk..", "kkk....kkk..", "............")

    // ---- Enemies ----
    val blob1 = sp("....kkkk....", "..kkllllkk..", ".kllllllllk.", ".klwkllwklk.", "kllkkllkklLk", "kllllllllllk", "kLllllllllLk", "kLLllllllLLk", ".kLLLLLLLLk.", "..kkkkkkkk..")
    val blob2 = sp("............", "....kkkk....", "..kkllllkk..", ".klwkllwklk.", "kllkkllkkllk", "kllllllllllk", "kLllllllllLk", "kLLLLLLLLLLk", "kkkkkkkkkkkk", "............")
    val spiky1 = sp("..k..k..k...", ".kpk.kpk.kpk", "kppkkppkkppk", "kpppppppppPk", "kpwkppppwkPk", "kpkkppppkkPk", "kppppkkppPPk", "kPPppppppPPk", ".kPPPPPPPPk.", "..kk.kk.kk..")
    val spiky2 = sp("...k..k..k..", "..kpk.kpk.kp", ".kppkkppkkpp", "kpppppppppPk", "kpwkppppwkPk", "kpkkppppkkPk", "kppppkkppPPk", "kPPppppppPPk", ".kPPPPPPPPk.", ".kk.kk.kk...")
    val soldier = sp(
        "...kkkkk....", "..kPPPPPk...", "..kPssssk...", "..ksskskk...", "..kssssk....", "...kkkk.....",
        "kkkkxxxxk...", "kxggxxxxxk..", ".kkkkxxkxk..", "...kxxxxks..", "...kGGGGkk..", "...kGGkGGk..",
        "...kGk.kGGk.", "..kGk...kGk.", ".kXXk...kXXk", ".kkkk...kkkk")
    val turret = sp("....kkkk....", "...kxxxxk...", "..kxhhhhxk..", "kkkxhrrhxkkk", "kxxxhrrhxxxk", "kxxxhhhhxxxk", "kXXXXXXXXXXk", "kXGGGGGGGGXk", "kXGXXXXXXGXk", "kkkkkkkkkkkk")
    val drone1 = sp("kkkk....kkkk", ".kk......kk.", "..kkkkkkkk..", ".kxxxxxxxxk.", "kxxhrrrrhxxk", "kxxhrwwrhxxk", ".kxxxxxxxxk.", "..kkkkkkkk..")
    val drone2 = sp("............", "kkkkk..kkkkk", "..kkkkkkkk..", ".kxxxxxxxxk.", "kxxhrrrrhxxk", "kxxhrwwrhxxk", ".kxxxxxxxxk.", "..kkkkkkkk..")
    val boulder = sp("...kkkkkk...", ".kkxxxxhxkk.", ".kxxhxxxxxk.", "kxxxxxxxXxxk", "kxhxxXxxxxxk", "kxxxxxxxhxxk", "kxXxxhxxxxXk", "kxxxxxxxxxxk", ".kxxxXxxxxk.", ".kkxxxxxxkk.", "...kkkkkk...")

    // ---- Pickups and effects ----
    val coin1 = sp("..kkkk..", ".kyyyyk.", "kyywyyyk", "kywyyyok", "kyyyyyok", "kyyyyook", ".kyoook.", "..kkkk..")
    val coin2 = sp("...kk...", "..kyyk..", "..kywk..", "..kyyk..", "..kyyk..", "..kyok..", "..kyok..", "...kk...")
    val gem = sp("...kkkkk...", "..kcwccck..", ".kcwccccek.", "kkkkkkkkkkk", ".kceccceek.", "..keccceek.", "...keceek..", "....keek...", ".....kk....")
    val heart = sp(".kk..kk.", "krrkkrrk", "krwrrrrk", "krrrrrRk", ".krrrRk.", "..krRk..", "...kk...")
    val puff = sp("..w..w..", ".w....w.", "w..ww..w", "..w..w..", "w..ww..w", ".w....w.", "..w..w..")

    // ---- Ship and space enemies (Star Blaster) ----
    val ship = sp("......kk......", ".....kcck.....", ".....kcck.....", "....kbccbk....", "....kbbbbk....", "...kbbwwbbk...",
        "k..kbbwwbbk..k", "kk.kbbbbbbk.kk", "krkkbddddbkkrk", "kbbbbdbbdbbbbk", "kbbbbbbbbbbbbk", "kddkkddddkkddk", ".kk.kokkok.kk.", "....kyk.kyk...")
    val scout = sp("k..........k", "kk.kkkkkk.kk", "kpkpppppPkpk", ".kppwkkwppk.", "..kpppppPk..", "...kpPPPk...", "....kkkk....")
    val fighter = sp("kk...kk...kk", "krk.krrk.krk", "krrkrrrrkrrk", "kRrrrwwrrrRk", ".kRrrrrrrRk.", "..kRRrrRRk..", "...kkRRkk...", ".....kk.....")
    val tank = sp("..kkkkkkkk..", ".kxxxxxxxxk.", "kxxhhxxhhxxk", "kxhggxxgghxk", "kxxxxrrxxxxk", "kXXxrwwrxXXk", "kXXxxrrxxXXk", ".kXXXXXXXXk.", "..kkXkkXkk..", "...kk..kk...")
    val rock = sp("...kkkk...", ".kknnnNkk.", "kknNnnnNkk", "knnnnNnnnk", "kNnnnnnnNk", "knnNnnnnnk", "kknnnnNnkk", ".kkNnnnkk.", "...kkkk...")
    val powP = sp(".kkkkkk.", "kooooook", "kowwwook", "kowoowok", "kowwwook", "kowoooook", "kooooook", ".kkkkkk.")
    val powS = sp(".kkkkkk.", "keeeeeek", "kewwweek", "kewoeeek", "keewweek", "keeeewek", "kewwweek", ".kkkkkk.")

    // ---- 16×16 tiles ----
    val grass = sp("llllllllllllllll", "lLllllLllllllLll", "LkLlLLkLlLLlLkLL", "kNkLkNNkLkkLkNkk", "nnnNnnnnNnnnnnNn", "nNnnnnnnnnnNnnnn",
        "nnnnnNnnnnnnnnnn", "nnNnnnnnnNnnnNnn", "nnnnnnnNnnnnnnnn", "Nnnnnnnnnnnnnnnn", "nnnnNnnnnnNnnnnn", "nnnnnnnnnnnnnNnn",
        "nNnnnnnnnnnnnnnn", "nnnnnnNnnnnnnnnn", "nnnnnnnnnnnNnnnn", "nnnNnnnnnnnnnnnN")
    val dirt = sp("nnnnnnnnNnnnnnnn", "nNnnnnnnnnnNnnnn", "nnnnnNnnnnnnnnnn", "nnNnnnnnnNnnnNnn", "nnnnnnnNnnnnnnnn", "Nnnnnnnnnnnnnnnn",
        "nnnnNnnnnnNnnnnn", "nnnnnnnnnnnnnNnn", "nNnnnnnnnnnnnnnn", "nnnnnnNnnnnnnnnn", "nnnnnnnnnnnNnnnn", "nnnNnnnnnnnnnnnN",
        "nnnnnnnnNnnnnnnn", "nNnnnnnnnnnNnnnn", "nnnnnNnnnnnnnnnn", "nnNnnnnnnNnnnNnn")
    val brick = sp("kkkkkkkkkkkkkkkk", "rrrrrrrkrrrrrrrk", "rwrrrrrkrwrrrrrk", "RRRRRRRkRRRRRRRk", "kkkkkkkkkkkkkkkk", "rrrkrrrrrrrkrrrr",
        "rwrkrwrrrrrkrwrr", "RRRkRRRRRRRkRRRR", "kkkkkkkkkkkkkkkk", "rrrrrrrkrrrrrrrk", "rwrrrrrkrwrrrrrk", "RRRRRRRkRRRRRRRk",
        "kkkkkkkkkkkkkkkk", "rrrkrrrrrrrkrrrr", "rwrkrwrrrrrkrwrr", "RRRkRRRRRRRkRRRR")
    val bonus = sp("kkkkkkkkkkkkkkkk", "kpppppppppppppPk", "kpwppppppppppPPk", "kpppppkkppppppPk", "kppppkwykpppppPk", "kpppkwyyykppppPk",
        "kpkkkyyyyykkkpPk", "kpkyyyyyyyyyykPk", "kppkyyyyyyyykpPk", "kpppkyyyyyykppPk", "kpppkyykkyykppPk", "kppkyykppkyykpPk",
        "kppkkkppppkkkpPk", "kppppppppppppPPk", "kPPPPPPPPPPPPPPk", "kkkkkkkkkkkkkkkk")
    val used = sp("kkkkkkkkkkkkkkkk", "kxxxxxxxxxxxxxXk", "kxhxxxxxxxxxxXXk", "kxxxxxxxxxxxxxXk", "kxxkxxxxxxxxkxXk", "kxxxxxxxxxxxxxXk",
        "kxxxxxxxxxxxxxXk", "kxxxxxxxxxxxxxXk", "kxxxxxxxxxxxxxXk", "kxxxxxxxxxxxxxXk", "kxxxxxxxxxxxxxXk", "kxxkxxxxxxxxkxXk",
        "kxxxxxxxxxxxxxXk", "kxxxxxxxxxxxxXXk", "kXXXXXXXXXXXXXXk", "kkkkkkkkkkkkkkkk")
    val metal = sp("kkkkkkkkkkkkkkkk", "khhhhhhhhhhhhhxk", "khkxxxxxxxxxxkxk", "khxxxxxxxxxxxxxk", "khxxxxxxxxxxxxxk", "khxxxxxxxxxxxxxk",
        "khxxxxxxxxxxxxxk", "khxxxxxxxxxxxxxk", "khxxxxxxxxxxxxxk", "khxxxxxxxxxxxxxk", "khxxxxxxxxxxxxxk", "khxxxxxxxxxxxxxk",
        "khxxxxxxxxxxxxxk", "khkxxxxxxxxxxkxk", "kxxxxxxxxxxxxxXk", "kkkkkkkkkkkkkkkk")
    val girder = sp("kkkkkkkkkkkkkkkk", "rrrrrrrrrrrrrrrr", "rkRRkRRkRRkRRkRR", "rRkRRkRRkRRkRRkR", "RRRRRRRRRRRRRRRR", "kkkkkkkkkkkkkkkk")
    val ladder = sp("kNk........kNk..", "knk........knk..", "knkkkkkkkkkknk..", "knnnnnnnnnnnnk..", "knkkkkkkkkkknk..", "knk........knk..",
        "knk........knk..", "knk........knk..", "knkkkkkkkkkknk..", "knnnnnnnnnnnnk..", "knkkkkkkkkkknk..", "knk........knk..",
        "knk........knk..", "knk........knk..", "knkkkkkkkkkknk..", "knnnnnnnnnnnnk..")
    val water1 = sp("eeeeeeeeeeeeeeee", "ewweeeeeeewweeee", "EeeeewweeeeeeewE", "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE",
        "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE",
        "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE", "EEEEEEEEEEEEEEEE")
    val flagPole = sp("..kk..", ".kyyk.", ".kyyk.", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..", "..kk..")
    val pennant = sp("kkkkkkkkk", "kfffffffk.", "kffwwffk..", "kfffffk...", "kffffk....", "kfffk.....", "kkkk......")
}

/**
 * On-screen game buttons with real multi-touch: hold right and tap jump at the same time.
 * Each button is a circle; [held] is true while any finger is on it, [hit] is true once per press.
 */
class Pad {
    class Btn(val id: Int, val label: String) { var cx = 0f; var cy = 0f; var r = 0f; var held = false; internal var pressedFlag = false; internal val fingers = HashSet<Int>() }
    val btns = ArrayList<Btn>()
    fun add(id: Int, label: String) = Btn(id, label).also { btns.add(it) }
    fun held(id: Int) = btns.firstOrNull { it.id == id }?.held == true
    /** True once per new press, then false until the finger lifts and presses again. */
    fun hit(id: Int): Boolean { val b = btns.firstOrNull { it.id == id } ?: return false; val v = b.pressedFlag; b.pressedFlag = false; return v }
    fun clear() = btns.forEach { it.held = false; it.pressedFlag = false; it.fingers.clear() }

    private fun find(x: Float, y: Float) = btns.minByOrNull { (it.cx - x) * (it.cx - x) + (it.cy - y) * (it.cy - y) }?.takeIf { b -> val dx = b.cx - x; val dy = b.cy - y; dx * dx + dy * dy < b.r * b.r * 1.7f }

    fun touch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { val i = e.actionIndex; down(e.getPointerId(i), e.getX(i), e.getY(i)) }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                // A finger sliding from one button to another (left → right) moves the press with it.
                val id = e.getPointerId(i); val now = find(e.getX(i), e.getY(i)); val was = btns.firstOrNull { id in it.fingers }
                if (now != was) { was?.let { it.fingers.remove(id); it.held = it.fingers.isNotEmpty() }; now?.let { if (it.fingers.isEmpty()) it.pressedFlag = true; it.fingers.add(id); it.held = true } }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> up(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_CANCEL -> clear()
        }
    }
    private fun down(id: Int, x: Float, y: Float) { val b = find(x, y) ?: return; if (b.fingers.isEmpty()) b.pressedFlag = true; b.fingers.add(id); b.held = true }
    private fun up(id: Int) { btns.forEach { if (it.fingers.remove(id)) it.held = it.fingers.isNotEmpty() } }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = me.khanamir.lifeos.theme.Type.semibold }
    private val path = android.graphics.Path()
    fun draw(c: Canvas) {
        for (b in btns) {
            fill.color = if (b.held) 0x88FFFFFF.toInt() else 0x40FFFFFF; c.drawCircle(b.cx, b.cy, b.r, fill)
            fill.color = if (b.held) 0xFF1B1B2F.toInt() else 0xDDFFFFFF.toInt()
            val s = b.r * 0.42f
            when (b.label) {
                "<", ">", "^", "v" -> {
                    path.reset()
                    when (b.label) {
                        "<" -> { path.moveTo(b.cx - s, b.cy); path.lineTo(b.cx + s * 0.6f, b.cy - s); path.lineTo(b.cx + s * 0.6f, b.cy + s) }
                        ">" -> { path.moveTo(b.cx + s, b.cy); path.lineTo(b.cx - s * 0.6f, b.cy - s); path.lineTo(b.cx - s * 0.6f, b.cy + s) }
                        "^" -> { path.moveTo(b.cx, b.cy - s); path.lineTo(b.cx - s, b.cy + s * 0.6f); path.lineTo(b.cx + s, b.cy + s * 0.6f) }
                        else -> { path.moveTo(b.cx, b.cy + s); path.lineTo(b.cx - s, b.cy - s * 0.6f); path.lineTo(b.cx + s, b.cy - s * 0.6f) }
                    }
                    path.close(); c.drawPath(path, fill)
                }
                else -> { txt.color = fill.color; txt.textSize = b.r * 0.62f; val f = txt.fontMetrics; c.drawText(b.label, b.cx, b.cy - (f.ascent + f.descent) / 2, txt) }
            }
        }
    }
}

/**
 * Tile world for the side-scrolling games: a grid of 16-pixel tiles and an axis-separated mover that slides a
 * box against solid tiles (the classic 8-bit approach: move on x, push out; move on y, push out).
 */
class TileWorld(val w: Int, val h: Int) {
    val t = ByteArray(w * h)          // 0 empty; see the games for the rest
    operator fun get(x: Int, y: Int): Int = if (x < 0 || x >= w) 9 else if (y < 0) 0 else if (y >= h) 0 else t[y * w + x].toInt()
    operator fun set(x: Int, y: Int, v: Int) { if (x in 0 until w && y in 0 until h) t[y * w + x] = v.toByte() }
    var solid: (Int) -> Boolean = { it != 0 }

    class Body(var x: Float, var y: Float, val bw: Float, val bh: Float) {
        var vx = 0f; var vy = 0f; var ground = false; var hitWall = false; var hitHead = -1   // hitHead: tile index bumped from below
    }

    private fun solidAt(px: Float, py: Float): Boolean { val tx = Math.floorDiv(px.toInt(), 16); val ty = Math.floorDiv(py.toInt(), 16); return solid(this[tx, ty]) }

    fun move(b: Body, dt: Float) {
        b.hitWall = false; b.hitHead = -1
        // x
        b.x += b.vx * dt
        if (b.vx > 0) { val ex = b.x + b.bw; if (solidAt(ex, b.y + 1) || solidAt(ex, b.y + b.bh - 1) || solidAt(ex, b.y + b.bh / 2)) { b.x = Math.floorDiv(ex.toInt(), 16) * 16f - b.bw - 0.01f; b.vx = 0f; b.hitWall = true } }
        else if (b.vx < 0) { if (solidAt(b.x, b.y + 1) || solidAt(b.x, b.y + b.bh - 1) || solidAt(b.x, b.y + b.bh / 2)) { b.x = (Math.floorDiv(b.x.toInt(), 16) + 1) * 16f + 0.01f; b.vx = 0f; b.hitWall = true } }
        // y
        b.y += b.vy * dt; b.ground = false
        if (b.vy > 0) {
            val ey = b.y + b.bh
            if (solidAt(b.x + 1, ey) || solidAt(b.x + b.bw - 1, ey)) { b.y = Math.floorDiv(ey.toInt(), 16) * 16f - b.bh; b.vy = 0f; b.ground = true }
        } else if (b.vy < 0) {
            val l = solidAt(b.x + 2, b.y); val r = solidAt(b.x + b.bw - 2, b.y)
            if (l || r) {
                val ty = Math.floorDiv(b.y.toInt(), 16)
                val cx = Math.floorDiv((b.x + b.bw / 2).toInt(), 16)
                val tx = if (solid(this[cx, ty])) cx else if (l) Math.floorDiv((b.x + 2).toInt(), 16) else Math.floorDiv((b.x + b.bw - 2).toInt(), 16)
                b.hitHead = ty * w + tx
                b.y = (ty + 1) * 16f; b.vy = 0f
            }
        }
        if (!b.ground && b.vy == 0f) { val ey = b.y + b.bh + 0.5f; b.ground = solidAt(b.x + 1, ey) || solidAt(b.x + b.bw - 1, ey) }
    }

    fun onGroundAt(px: Float, py: Float) = solidAt(px, py)
}

/** Fit a virtual screen of [vh] pixels tall into the view: whole-number scale when it fits, for even pixels. */
fun pixelScale(viewH: Int, vh: Int): Float { val s = viewH.toFloat() / vh; return if (s >= 2f) kotlin.math.floor(s) else s }

/** The 8-bit games' dark sky, with a soft gradient. */
fun skyPaint(h: Float, top: Int, bottom: Int) = Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 0f, h, top, bottom, android.graphics.Shader.TileMode.CLAMP) }

@Suppress("unused") private val keepTheme = Theme
