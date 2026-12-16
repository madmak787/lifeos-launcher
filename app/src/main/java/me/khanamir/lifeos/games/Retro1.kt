package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import me.khanamir.lifeos.theme.Theme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 8-bit games, our own: drawn in pixel art, played with on-screen buttons. */
object Retro {
    val defs: List<GameDef> = listOf(
        GameDef("pixelrun", "Pixel Run", "Run and jump to the flag. Stomp blobs, dodge the spiky ones, hit purple blocks for coins") { c, l, h -> PixelRunGame(c, l, h) },
        GameDef("rungun", "Run & Gun", "Fight through to the gate and destroy its core. Hold the up arrow to aim high") { c, l, h -> RunGunGame(c, l, h) },
        GameDef("blaster", "Star Blaster", "Drag to fly; you fire by yourself. Clear every wave. Pick up P for more guns, S for a shield") { c, l, h -> StarBlasterGame(c, l, h) },
        GameDef("climb", "Mine Climb", "Climb the ladders to the gem. Jump over the boulders rolling down") { c, l, h -> MineClimbGame(c, l, h) },
    )
    const val L = 1; const val R = 2; const val A = 3; const val B = 4; const val U = 5; const val D = 6
    /** Height of the button strip under the 8-bit games. */
    fun padH() = Theme.dp(124)
}

/** Shared frame for the side-scrollers: the world on top, buttons in their own strip below. */
abstract class RetroGame(ctx: Context, level: Int, host: GameHost, salt: String, private val vh: Int) : MovingGame(ctx, level, host, salt) {
    protected val pad = Pad()
    protected var s = 1f; protected var ox = 0f; protected var oy = 0f
    protected var vw = 256f
    protected var clock = 0f
    private var sky: Paint? = null
    protected open val skyTop = 0xFF17183B.toInt()
    protected open val skyBottom = 0xFF3B2E6E.toInt()

    override fun pause() { super.pause(); pad.clear() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val worldH = h - Retro.padH()
        s = pixelScale(worldH.toInt(), vh); vw = w / s
        ox = 0f; oy = ((worldH - vh * s) / 2f).coerceAtLeast(0f)
        sky = skyPaint(vh * s, skyTop, skyBottom)
        layoutPad(w.toFloat(), h.toFloat())
    }

    /** Default buttons: left and right on the left, A (and B) on the right. */
    protected open fun layoutPad(w: Float, h: Float) {
        val r = Theme.dp(32); val cy = h - Retro.padH() / 2
        pad.btns.forEach { b ->
            b.r = r
            when (b.id) {
                Retro.L -> { b.cx = Theme.dp(14) + r; b.cy = cy }
                Retro.R -> { b.cx = Theme.dp(26) + r * 3; b.cy = cy }
                Retro.U -> { b.cx = Theme.dp(20) + r * 2; b.cy = cy - r * 1.25f; b.r = r * 0.78f }
                Retro.A -> { b.cx = w - Theme.dp(14) - r; b.cy = cy - (if (pad.btns.any { it.id == Retro.B }) r * 0.55f else 0f) }
                Retro.B -> { b.cx = w - Theme.dp(26) - r * 3; b.cy = cy + r * 0.45f }
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (startTap(e)) { invalidate(); return true }
        pad.touch(e); return true
    }

    final override fun draw2(c: Canvas) {
        val dt = if (started && !paused && !over) dt() else 0f
        if (dt > 0f) { clock += dt; step(dt) }
        c.drawColor(0xFF0E0F24.toInt())
        c.save(); c.translate(ox, oy); c.clipRect(0f, 0f, width.toFloat(), vh * s)
        sky?.let { c.drawRect(0f, 0f, width.toFloat(), vh * s, it) }
        world(c)
        c.restore()
        // Button strip
        fill.color = 0xFF14152E.toInt(); c.drawRect(0f, height - Retro.padH(), width.toFloat(), height.toFloat(), fill)
        pad.draw(c)
        if (!started) overlay(c, startText()) else if (paused) overlay(c, "Paused · tap to go on")
    }
    protected open fun startText() = "Tap to start"
    abstract fun step(dt: Float)
    abstract fun world(c: Canvas)

    /** Far hills and clouds that move slower than the ground. */
    protected fun parallax(c: Canvas, camX: Float, hill: Int, cloud: Int) {
        fill.color = cloud
        for (i in 0..6) {
            val x = ((i * 97f - camX * 0.15f) % (vw + 80f) + vw + 80f) % (vw + 80f) - 40f; val y = 22f + (i * 37 % 50)
            c.drawRect(x * s, y * s, (x + 28) * s, (y + 6) * s, fill); c.drawRect((x + 6) * s, (y - 5) * s, (x + 20) * s, y * s, fill)
        }
        fill.color = hill
        for (i in 0..5) {
            val x = ((i * 140f - camX * 0.35f) % (vw + 160f) + vw + 160f) % (vw + 160f) - 80f
            c.drawCircle(x * s, (vh - 30f) * s, (58f + (i % 3) * 14f) * s, fill)
        }
    }

    protected fun hearts(c: Canvas, n: Int) { for (i in 0 until n) Sprite.draw(c, Px.heart, 6f + i * 10f, 6f, s) }
}

// ======================================================================================================
// Pixel Run — jump-and-run platformer
// ======================================================================================================
class PixelRunGame(ctx: Context, level: Int, host: GameHost) : RetroGame(ctx, level, host, "pixelrun", 224) {
    private val len = (90 + level * 14).coerceAtMost(260)
    private val world = TileWorld(len, 14).apply { solid = { it in 1..6 } }
    private val top = IntArray(len) { 99 }
    private class Mob(val b: TileWorld.Body, val spiky: Boolean) { var dir = -1f; var alive = true; var dead = 0f }
    private val mobs = ArrayList<Mob>()
    private val coins = HashSet<Int>()
    private class Pop(val x: Float, var y: Float, var t: Float, val coin: Boolean)
    private val pops = ArrayList<Pop>()
    private val pl = TileWorld.Body(24f, 0f, 10f, 15f)
    private var facing = 1; private var coyote = 0f; private var buffer = 0f; private var inv = 0f
    private var lives = 3; private var got = 0; private var checkCol = 2; private var camX = 0f; private var walkT = 0f
    private val goal: Int; private val mid: Int

    init {
        pad.add(Retro.L, "<"); pad.add(Retro.R, ">"); pad.add(Retro.A, "A")
        var x = 0; var h = 12
        fun flat(n: Int) { for (i in x until min(len, x + n)) top[i] = h; x += n }
        flat(10)
        val enemyP = min(0.25f + level * 0.05f, 0.7f)
        while (x < len - 18) {
            val r = rnd.nextInt(100); val start = x
            when {
                r < 22 -> {   // pit with coins over it
                    val w = 2 + if (level >= 3) rnd.nextInt(2) else 0
                    for (i in x until x + w) coins.add((h - 3) * len + i)
                    x += w; flat(3)
                }
                r < 40 -> { h = (h + listOf(-2, -1, 1, 2)[rnd.nextInt(4)]).coerceIn(8, 12); flat(4 + rnd.nextInt(5)) }
                r < 60 -> {   // blocks overhead
                    val n = 6 + rnd.nextInt(4); flat(n)
                    for (i in start + 1 until start + n - 1) if (h - 4 >= 2) {
                        val b = if (rnd.nextInt(3) == 0) 4 else 3
                        world[i, h - 4] = b
                        if (b == 3 && rnd.nextInt(3) == 0) coins.add((h - 5) * len + i)
                    }
                }
                r < 72 -> {   // stairs
                    val n = 7; flat(n)
                    for (k in 0 until 3) for (j in 0..k) { world[start + 1 + k, h - 1 - j] = 6; world[start + 5 - k, h - 1 - j] = 6 }
                }
                else -> { val n = 4 + rnd.nextInt(6); flat(n); if (rnd.nextBoolean()) for (i in start + 1 until start + n - 1) coins.add((h - 2) * len + i) }
            }
            // Enemies wander on longer flat ground.
            if (x - start >= 5 && start > 14 && rnd.nextFloat() < enemyP) {
                val col = start + 2 + rnd.nextInt(max(1, x - start - 3))
                if (top[col] in 1..13 && world[col, top[col] - 1] == 0) {
                    val spiky = level >= 4 && rnd.nextFloat() < 0.3f
                    mobs.add(Mob(TileWorld.Body(col * 16f + 2, top[col] * 16f - 10, 12f, 10f), spiky))
                }
            }
        }
        flat(len - x)
        for (i in 0 until len) if (top[i] < 99) { world[i, top[i]] = 1; for (y in top[i] + 1 until 14) world[i, y] = 2 }
        goal = len - 7
        mid = (len / 2 downTo 1).first { top[it] < 99 && top[it - 1] < 99 && top[it + 1] < 99 }
        // Nothing may sit inside the ground or blocks.
        coins.removeAll { world.t[it] != 0.toByte() }
        spawn()
        host.status("Level $level · reach the flag")
    }

    private fun spawn() { pl.x = checkCol * 16f + 3; pl.y = top[checkCol] * 16f - pl.bh - 1; pl.vx = 0f; pl.vy = 0f; inv = 1.4f; camX = max(0f, pl.x - vw * 0.4f) }

    private fun die(why: String) {
        lives--; host.thud(); pad.clear()
        if (lives <= 0) { finishLose(why); return }
        spawn()
    }

    override fun step(dt: Float) {
        val dir = (if (pad.held(Retro.R)) 1 else 0) - (if (pad.held(Retro.L)) 1 else 0)
        if (dir != 0) { pl.vx = (pl.vx + dir * 900f * dt).coerceIn(-115f, 115f); facing = dir }
        else { val f = 1100f * dt; pl.vx = if (abs(pl.vx) <= f) 0f else pl.vx - f * Math.signum(pl.vx) }
        if (pad.hit(Retro.A)) buffer = 0.12f
        coyote = if (pl.ground) 0.09f else coyote - dt; buffer -= dt
        if (buffer > 0 && coyote > 0) { pl.vy = -395f; buffer = 0f; coyote = 0f; host.tick() }
        pl.vy = (pl.vy + 1400f * dt * (if (pl.vy < 0 && !pad.held(Retro.A)) 2.3f else 1f)).coerceAtMost(560f)
        world.move(pl, dt)
        if (pl.x < 0) pl.x = 0f
        walkT += abs(pl.vx) * dt
        inv -= dt
        if (pl.hitHead >= 0) {
            val tx = pl.hitHead % len; val ty = pl.hitHead / len
            when (world[tx, ty]) {
                4 -> { world[tx, ty] = 5; got++; pops.add(Pop(tx * 16f + 4, ty * 16f - 10, 0f, true)); host.tick() }
                3 -> { world[tx, ty] = 0; pops.add(Pop(tx * 16f + 4, ty * 16f + 4, 0f, false)); coins.remove((ty - 1) * len + tx).let { if (it) { got++; pops.add(Pop(tx * 16f + 4, ty * 16f - 26, 0f, true)) } } }
            }
        }
        // Coins
        val c0 = Math.floorDiv(pl.x.toInt(), 16); val c1 = Math.floorDiv((pl.x + pl.bw).toInt(), 16)
        val r0 = Math.floorDiv(pl.y.toInt(), 16); val r1 = Math.floorDiv((pl.y + pl.bh).toInt(), 16)
        for (cx in c0..c1) for (cy in r0..r1) if (coins.remove(cy * len + cx)) { got++; host.tick() }
        if (pl.y > 14 * 16) { die("Fell in a pit"); return }
        // Enemies
        val speed = 28f + level * 1.6f
        for (m in mobs) {
            if (!m.alive) { m.dead -= dt; continue }
            if (abs(m.b.x - pl.x) > vw + 64) continue
            m.b.vx = m.dir * (if (m.spiky) speed * 0.85f else speed)
            m.b.vy = (m.b.vy + 1400f * dt).coerceAtMost(560f)
            world.move(m.b, dt)
            if (m.b.hitWall) m.dir = -m.dir
            else if (m.b.ground && !world.onGroundAt(if (m.dir > 0) m.b.x + m.b.bw + 1 else m.b.x - 1, m.b.y + m.b.bh + 2)) m.dir = -m.dir
            if (m.b.y > 14 * 16) { m.alive = false; continue }
            if (pl.x < m.b.x + m.b.bw && pl.x + pl.bw > m.b.x && pl.y < m.b.y + m.b.bh && pl.y + pl.bh > m.b.y) {
                if (!m.spiky && pl.vy > 40 && pl.y + pl.bh - m.b.y < 8) { m.alive = false; m.dead = 0.4f; pl.vy = if (pad.held(Retro.A)) -380f else -250f; got++; host.tick() }
                else if (inv <= 0) { die(if (m.spiky) "Ouch, spikes" else "A blob got you"); return }
            }
        }
        mobs.removeAll { !it.alive && it.dead <= 0 }
        pops.forEach { it.t += dt; it.y -= 60 * dt }; pops.removeAll { it.t > 0.5f }
        if (pl.x > mid * 16 && checkCol < mid) { checkCol = mid; host.tick(); pops.add(Pop(mid * 16f, (top[mid] - 3) * 16f, 0f, false)) }
        if (pl.x + pl.bw >= goal * 16 + 4) { finishWin(); return }
        camX = (pl.x - vw * 0.4f).coerceIn(0f, max(0f, len * 16 - vw))
        host.status("◎ $got · ${"♥".repeat(lives)} · ${((pl.x / (goal * 16)) * 100).toInt().coerceIn(0, 100)}%")
    }

    override fun world(c: Canvas) {
        parallax(c, camX, 0xFF2B2F63.toInt(), 0xFF3C3F7A.toInt())
        c.save(); c.translate(-camX * s, 0f)
        val t0 = max(0, (camX / 16).toInt() - 1); val t1 = min(len - 1, ((camX + vw) / 16).toInt() + 1)
        for (tx in t0..t1) for (ty in 0 until 14) {
            val sp = when (world[tx, ty]) { 1 -> Px.grass; 2 -> Px.dirt; 3 -> Px.brick; 4 -> Px.bonus; 5 -> Px.used; 6 -> Px.metal; else -> null } ?: continue
            Sprite.draw(c, sp, tx * 16f, ty * 16f, s)
        }
        val coinSp = if ((clock * 4).toInt() % 2 == 0) Px.coin1 else Px.coin2
        for (i in coins) { val tx = i % len; if (tx in t0..t1) Sprite.draw(c, coinSp, tx * 16f + 4, (i / len) * 16f + 4, s) }
        // Checkpoint and goal flags
        val mt = top[mid]; Sprite.draw(c, Px.flagPole, mid * 16f + 5, (mt - 2) * 16f + 8, s); Sprite.draw(c, Px.pennant, mid * 16f + 9, (mt - 2) * 16f + 8, s, alpha = if (checkCol == mid) 255 else 110)
        val gt = top[goal]; for (k in 1..5) Sprite.draw(c, Px.flagPole, goal * 16f + 5, (gt - k) * 16f, s)
        Sprite.draw(c, Px.pennant, goal * 16f + 9, (gt - 5) * 16f + 3 + abs(sin(clock * 2)) * 2, s)
        for (m in mobs) {
            val f = (clock * 5).toInt() % 2 == 0
            val sp = if (m.spiky) (if (f) Px.spiky1 else Px.spiky2) else if (!m.alive) Px.blob2 else (if (f) Px.blob1 else Px.blob2)
            Sprite.draw(c, sp, m.b.x, m.b.y, s, m.dir > 0, if (m.alive) 255 else 140)
        }
        pops.forEach { Sprite.draw(c, if (it.coin) Px.coin1 else Px.puff, it.x, it.y, s, alpha = (255 * (1 - it.t / 0.5f)).toInt().coerceIn(0, 255)) }
        if (inv <= 0 || (clock * 12).toInt() % 2 == 0) {
            val sp = if (!pl.ground) Px.pipJump else if (abs(pl.vx) > 8) (if ((walkT / 10).toInt() % 2 == 0) Px.pipWalk1 else Px.pipWalk2) else Px.pipIdle
            Sprite.draw(c, sp, pl.x - 1, pl.y - 1, s, facing < 0)
        }
        c.restore()
        hearts(c, lives)
    }
}

// ======================================================================================================
// Mine Climb — ladders and rolling boulders, one screen per level
// ======================================================================================================
class MineClimbGame(ctx: Context, level: Int, host: GameHost) : RetroGame(ctx, level, host, "climb", 256) {
    // Tiles: 7 girder, 8 ladder, 9 girder with a ladder through it
    private val world = TileWorld(14, 16)
    private val floors = intArrayOf(15, 12, 9, 6, 3)
    private val pl = TileWorld.Body(20f, 0f, 10f, 15f)
    private var climbing = false; private var facing = 1; private var inv = 0f; private var lives = 3; private var jumped = 0
    private class Rock(val b: TileWorld.Body, var dir: Float) { var through = -1; var counted = false; var spin = 0f }
    private val rocks = ArrayList<Rock>()
    private var nextRock = 1.2f
    private val gemX = 6 * 16f + 2; private val gemY = 1 * 16f - 9

    override val skyTop = 0xFF120F1E.toInt()
    override val skyBottom = 0xFF2B1F33.toInt()

    init {
        pad.add(Retro.L, "<"); pad.add(Retro.R, ">"); pad.add(Retro.U, "^"); pad.add(Retro.D, "v"); pad.add(Retro.A, "A")
        // Floors with a gap at alternating ends, so boulders zigzag down.
        floors.forEachIndexed { i, row ->
            for (x in 0 until 14) world[x, row] = 7
            if (i in 1..3) { val gapLeft = i % 2 == 1; val g = if (gapLeft) 0..1 else 12..13; if (row != 15) for (x in g) world[x, row] = 0 }
        }
        for (x in 0 until 14) world[x, 3] = 7; world[12, 3] = 0; world[13, 3] = 0     // top floor: gap right
        for (x in 5..8) world[x, 1] = 7                                                  // the gem ledge
        // Ladders between floors, away from the gaps
        for (i in 0 until floors.size - 1) {
            val lo = floors[i]; val hi = floors[i + 1]
            val n = if (level < 4) 2 else 1 + rnd.nextInt(2)
            val cols = (3..10).shuffled(rnd).take(n)
            for (col in cols) { for (y in hi until lo) world[col, y] = 8; world[col, hi] = 9 }
        }
        world[6, 2] = 8; world[6, 1] = 9
        world.solid = { it == 7 || it == 9 }
        pl.x = 48f; pl.y = 15 * 16f - pl.bh
        host.status("Level $level · climb to the gem")
    }

    override fun layoutPad(w: Float, h: Float) {
        val r = Theme.dp(28); val cy = h - Retro.padH() / 2; val cx = Theme.dp(16) + r * 2.1f
        pad.btns.forEach { b ->
            b.r = r
            when (b.id) {
                Retro.L -> { b.cx = cx - r * 1.55f; b.cy = cy }
                Retro.R -> { b.cx = cx + r * 1.55f; b.cy = cy }
                Retro.U -> { b.cx = cx; b.cy = cy - r * 1.1f; b.r = r * 0.85f }
                Retro.D -> { b.cx = cx; b.cy = cy + r * 1.1f; b.r = r * 0.85f }
                Retro.A -> { b.cx = w - Theme.dp(18) - r * 1.2f; b.cy = cy; b.r = r * 1.2f }
            }
        }
    }

    private fun ladderAt(px: Float, py: Float): Boolean { val t = world[Math.floorDiv(px.toInt(), 16), Math.floorDiv(py.toInt(), 16)]; return t == 8 || t == 9 }

    private fun hurt() {
        lives--; host.thud(); pad.clear(); climbing = false
        if (lives <= 0) { finishLose("Flattened by a boulder"); return }
        inv = 1.6f; pl.x = 48f; pl.y = 15 * 16f - pl.bh; pl.vx = 0f; pl.vy = 0f
        rocks.removeAll { it.b.y > 11 * 16 }
    }

    override fun step(dt: Float) {
        inv -= dt
        val cx = pl.x + pl.bw / 2
        val up = pad.held(Retro.U); val down = pad.held(Retro.D)
        if (!climbing && pl.ground) {
            if (up && ladderAt(cx, pl.y + pl.bh - 2)) climbing = true
            else if (down && world[Math.floorDiv(cx.toInt(), 16), Math.floorDiv((pl.y + pl.bh + 2).toInt(), 16)] == 9) climbing = true
            if (climbing) { pl.x = Math.floorDiv(cx.toInt(), 16) * 16f + 8 - pl.bw / 2; pl.vx = 0f }
        }
        if (climbing) {
            pl.vy = if (up) -58f else if (down) 58f else 0f
            pl.y += pl.vy * dt
            val feet = pl.y + pl.bh; val lx = pl.x + pl.bw / 2
            // Climbed past the top of the ladder: stand on the girder it goes through.
            if (up && !ladderAt(lx, feet - 1)) { pl.y = Math.round(feet / 16f) * 16f - pl.bh; climbing = false }
            // Reached the floor below.
            else if (down) { val row = Math.floorDiv((feet + 1).toInt(), 16); if (world[Math.floorDiv(lx.toInt(), 16), row] == 7) { pl.y = row * 16f - pl.bh; climbing = false } }
            pl.ground = !climbing
        } else {
            val dir = (if (pad.held(Retro.R)) 1 else 0) - (if (pad.held(Retro.L)) 1 else 0)
            pl.vx = dir * 62f; if (dir != 0) facing = dir
            if (pad.hit(Retro.A) && pl.ground) { pl.vy = -270f; host.tick() }
            pl.vy = (pl.vy + 1000f * dt).coerceAtMost(420f)
            world.move(pl, dt)
            pl.x = pl.x.coerceIn(0f, 14 * 16 - pl.bw)
        }
        // Boulders
        nextRock -= dt
        if (nextRock <= 0) { rocks.add(Rock(TileWorld.Body(18f, 3 * 16f - 11, 12f, 11f), 1f)); nextRock = (2.6f - level * 0.13f).coerceAtLeast(0.9f) + rnd.nextFloat() * 0.8f }
        val speed = 52f + level * 3f
        for (r in rocks) {
            val wasGround = r.b.ground
            r.b.vx = r.dir * speed; r.b.vy = (r.b.vy + 900f * dt).coerceAtMost(380f)
            // Sometimes a boulder drops down a ladder instead of rolling past it.
            val col = Math.floorDiv((r.b.x + r.b.bw / 2).toInt(), 16); val below = Math.floorDiv((r.b.y + r.b.bh + 2).toInt(), 16)
            if (r.through < 0 && r.b.ground && world[col, below] == 9 && abs((col * 16 + 8) - (r.b.x + r.b.bw / 2)) < 2 && rnd.nextFloat() < 0.18f + level * 0.02f) r.through = below
            if (r.through >= 0) { world.solid = { it == 7 }; r.b.vx = 0f }
            world.move(r.b, dt)
            world.solid = { it == 7 || it == 9 }
            if (r.through >= 0 && r.b.y > r.through * 16 + 4) r.through = -1
            if (!wasGround && r.b.ground) r.dir = if (r.through >= 0) r.dir else -r.dir
            r.spin += r.dir * speed * dt
            if (r.b.hitWall) r.dir = -r.dir
            // Jumping over one scores; touching one hurts.
            val overlap = pl.x < r.b.x + r.b.bw - 2 && pl.x + pl.bw > r.b.x + 2 && pl.y < r.b.y + r.b.bh - 2 && pl.y + pl.bh > r.b.y + 2
            if (overlap && inv <= 0) { hurt(); return }
            if (!r.counted && !pl.ground && !climbing && abs(pl.x - r.b.x) < 6 && pl.y + pl.bh < r.b.y && r.b.y - pl.y < 40) { r.counted = true; jumped++; host.tick() }
        }
        rocks.removeAll { it.b.x > 14 * 16 + 8 || it.b.x < -20 || it.b.y > 17 * 16 }
        if (abs(pl.x + pl.bw / 2 - (gemX + 5)) < 10 && abs(pl.y + pl.bh - (gemY + 9)) < 6) { finishWin(); return }
        host.status("${"♥".repeat(lives)} · jumped $jumped")
    }

    override fun world(c: Canvas) {
        val ox2 = ((vw - 14 * 16) / 2).coerceAtLeast(0f)
        c.save(); c.translate(ox2 * s, 0f)
        fill.color = 0xFF221A2C.toInt(); c.drawRect(0f, 0f, 14 * 16 * s, 256 * s, fill)
        for (tx in 0 until 14) for (ty in 0 until 16) {
            when (world[tx, ty]) {
                7 -> Sprite.draw(c, Px.girder, tx * 16f, ty * 16f, s)
                8 -> Sprite.draw(c, Px.ladder, tx * 16f + 1, ty * 16f, s)
                9 -> { Sprite.draw(c, Px.ladder, tx * 16f + 1, ty * 16f, s); Sprite.draw(c, Px.girder, tx * 16f, ty * 16f, s) }
            }
        }
        // Boulder chute at the top left
        fill.color = 0xFF4A4E58.toInt(); c.drawRect(0f, 1 * 16f * s, 28 * s, 3 * 16f * s, fill)
        fill.color = 0xFF1B1B2F.toInt(); c.drawRect(4 * s, 2 * 16f * s, 24 * s, 3 * 16f * s, fill)
        Sprite.draw(c, Px.gem, gemX, gemY + sin(clock * 3) * 1.5f, s)
        for (r in rocks) { c.save(); c.rotate(r.spin * 3f, (r.b.x + 6) * s, (r.b.y + 5.5f) * s); Sprite.draw(c, Px.boulder, r.b.x, r.b.y, s); c.restore() }
        if (inv <= 0 || (clock * 12).toInt() % 2 == 0) {
            val sp = if (climbing) (if ((pl.y / 6).toInt() % 2 == 0) Px.pipWalk1 else Px.pipWalk2) else if (!pl.ground) Px.pipJump else if (abs(pl.vx) > 1) (if ((clock * 8).toInt() % 2 == 0) Px.pipWalk1 else Px.pipWalk2) else Px.pipIdle
            Sprite.draw(c, sp, pl.x - 1, pl.y - 1, s, facing < 0 && !climbing)
        }
        c.restore()
        hearts(c, lives)
    }
}
