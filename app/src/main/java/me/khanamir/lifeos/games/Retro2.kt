package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import me.khanamir.lifeos.theme.Theme
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ======================================================================================================
// Run & Gun — side-scrolling shooter with a gate core at the end
// ======================================================================================================
class RunGunGame(ctx: Context, level: Int, host: GameHost) : RetroGame(ctx, level, host, "rungun", 224) {
    // Tiles: 1 grass, 2 dirt, 6 metal, 10 water (not solid, deadly)
    private val len = (100 + level * 10).coerceAtMost(240)
    private val world = TileWorld(len, 14).apply { solid = { it == 1 || it == 2 || it == 6 } }
    private val pl = TileWorld.Body(24f, 0f, 10f, 15f)
    private var facing = 1; private var inv = 0f; private var lives = 3; private var camX = 0f; private var cool = 0f; private var walkT = 0f
    private var coyote = 0f
    private class Shot(var x: Float, var y: Float, val vx: Float, val vy: Float, val mine: Boolean) { var dead = false }
    private val shots = ArrayList<Shot>()
    private open inner class Foe(val kind: Int, var x: Float, var y: Float) { var hp = when (kind) { 1 -> 3; else -> 1 }; var t = 0f; var awake = false; var dir = -1f; var vy = 0f; var dead = 0f; val baseY = y; var fire = 1f }
    private val foes = ArrayList<Foe>()        // kind 0 soldier, 1 turret, 2 drone
    private class Boom(val x: Float, val y: Float) { var t = 0f }
    private val booms = ArrayList<Boom>()
    private val gateCol = len - 6
    private var coreHp = 16 + level * 4; private val coreMax = coreHp
    private val coreX = gateCol * 16f + 2; private val coreY = 7 * 16f
    private var kills = 0
    private var gateFire = 1.5f

    override val skyTop = 0xFF1A1030.toInt()
    override val skyBottom = 0xFF5A2A3A.toInt()

    init {
        pad.add(Retro.L, "<"); pad.add(Retro.R, ">"); pad.add(Retro.U, "^"); pad.add(Retro.A, "A"); pad.add(Retro.B, "B")
        var x = 0
        fun ground(n: Int) { for (i in x until min(len, x + n)) { world[i, 12] = 1; world[i, 13] = 2 }; x += n }
        ground(14)
        while (x < gateCol - 10) {
            val r = rnd.nextInt(100); val start = x
            when {
                r < 20 -> { val w = 2 + (if (level >= 3) rnd.nextInt(2) else 0); for (i in x until x + w) { world[i, 12] = 10; world[i, 13] = 10 }; x += w; ground(4) }
                r < 45 -> { val n = 8 + rnd.nextInt(5); ground(n); val py = 8 + rnd.nextInt(2); for (i in start + 2 until start + n - 2) world[i, py] = 6
                            if (rnd.nextInt(2) == 0) foes.add(Foe(1, (start + 3 + rnd.nextInt(max(1, n - 6))) * 16f + 2, py * 16f - 10)) }
                else -> ground(5 + rnd.nextInt(6))
            }
            if (start > 16) {
                if (rnd.nextFloat() < 0.55f + level * 0.04f) foes.add(Foe(0, (start + 2) * 16f, 12 * 16f - 16))
                if (rnd.nextFloat() < 0.22f + level * 0.04f) foes.add(Foe(1, (x - 2) * 16f + 2, 12 * 16f - 10))
                if (level >= 2 && rnd.nextFloat() < 0.25f + level * 0.03f) foes.add(Foe(2, (start + 4) * 16f, 50f + rnd.nextInt(40)))
            }
        }
        ground(len - x)
        foes.removeAll { world[(it.x / 16).toInt(), 12] == 10 && it.kind != 2 }
        // The gate: a metal wall with its core in the middle
        for (y in 2 until 12) { world[gateCol + 1, y] = 6; world[gateCol + 2, y] = 6; world[gateCol + 3, y] = 6 }
        pl.y = 12 * 16f - pl.bh
        host.status("Level $level · reach the gate")
    }

    private fun die(why: String) {
        lives--; host.thud(); pad.clear()
        if (lives <= 0) { finishLose(why); return }
        // Back on solid ground at the left edge of the view
        var col = max(0, (camX / 16).toInt() + 1)
        while (col < len - 1 && world[col, 12] != 1) col++
        pl.x = col * 16f + 3; pl.y = 12 * 16f - pl.bh; pl.vx = 0f; pl.vy = 0f; inv = 1.8f
        shots.removeAll { !it.mine }
    }

    private fun hitBox(fx: Float, fy: Float, w: Float, h: Float) = pl.x < fx + w && pl.x + pl.bw > fx && pl.y < fy + h && pl.y + pl.bh > fy

    override fun step(dt: Float) {
        val dir = (if (pad.held(Retro.R)) 1 else 0) - (if (pad.held(Retro.L)) 1 else 0)
        pl.vx = dir * 92f; if (dir != 0) facing = dir
        coyote = if (pl.ground) 0.08f else coyote - dt
        if (pad.hit(Retro.A) && coyote > 0) { pl.vy = -380f; coyote = 0f; host.tick() }
        pl.vy = (pl.vy + 1300f * dt * (if (pl.vy < 0 && !pad.held(Retro.A)) 2f else 1f)).coerceAtMost(540f)
        world.move(pl, dt)
        pl.x = pl.x.coerceIn(camX, len * 16f - pl.bw)
        walkT += abs(pl.vx) * dt; inv -= dt
        if (pl.y > 12 * 16 + 4 && world[((pl.x + 5) / 16).toInt(), 12] == 10) { booms.add(Boom(pl.x, pl.y - 6)); die("Fell in the water"); return }
        if (pl.y > 14 * 16) { die("Fell"); return }
        // Fire: straight ahead, or up-diagonal while ^ is held
        cool -= dt
        if (pad.held(Retro.B) && cool <= 0 && shots.count { it.mine } < 5) {
            val up = pad.held(Retro.U)
            val vx = if (up) facing * 220f else facing * 310f; val vy = if (up) -220f else 0f
            shots.add(Shot(pl.x + (if (facing > 0) pl.bw else -2f), pl.y + (if (up) 2f else 7f), vx, vy, true)); cool = 0.16f
        }
        // Foes
        for (f in foes) {
            if (f.dead > 0) { f.dead -= dt; continue }
            if (!f.awake && f.x < camX + vw + 24) f.awake = true
            if (!f.awake) continue
            f.t += dt
            val dx = pl.x - f.x; val dy = pl.y - f.y
            when (f.kind) {
                0 -> {   // soldier: runs at you; from level 3 also shoots
                    f.dir = if (dx < 0) -1f else 1f
                    val nx = f.x + f.dir * (38f + level * 2f) * dt
                    if (world[((nx + 6) / 16).toInt(), 12] == 1) f.x = nx
                    f.fire -= dt
                    if (level >= 3 && f.fire <= 0 && abs(dx) < vw * 0.8f) { shots.add(Shot(f.x + 6, f.y + 7, f.dir * 120f, 0f, false)); f.fire = 2.4f - min(1.2f, level * 0.08f) }
                    if (inv <= 0 && hitBox(f.x + 1, f.y, 10f, 16f)) { die("Run over"); return }
                }
                1 -> {   // turret: aimed shots while on screen
                    f.fire -= dt
                    if (f.fire <= 0 && f.x < camX + vw && f.x > camX - 8) {
                        val a = atan2(dy - 2, dx); shots.add(Shot(f.x + 6, f.y + 3, cos(a) * 105f, sin(a) * 105f, false))
                        f.fire = (2.1f - level * 0.06f).coerceAtLeast(0.9f)
                    }
                    if (inv <= 0 && hitBox(f.x, f.y, 12f, 10f)) { die("Hit a turret"); return }
                }
                2 -> {   // drone: weaves, then swoops at you
                    f.x += (if (dx < 0) -1 else 1) * 26f * dt
                    f.y = f.baseY + sin(f.t * 3f) * 18f + (if (abs(dx) < 50) min(60f, (50 - abs(dx)) * 1.4f) else 0f)
                    if (inv <= 0 && hitBox(f.x, f.y, 12f, 8f)) { die("A drone got you"); return }
                }
            }
        }
        // Shots
        for (sh in shots) {
            sh.x += sh.vx * dt; sh.y += sh.vy * dt
            if (sh.x < camX - 8 || sh.x > camX + vw + 8 || sh.y < -8 || sh.y > 14 * 16) { sh.dead = true; continue }
            if (sh.mine && sh.x >= coreX - 3 && sh.x <= coreX + 15 && sh.y >= coreY - 3 && sh.y <= coreY + 19) { hitCore(); sh.dead = true; if (over) return; continue }
            if (world.solid(world[Math.floorDiv(sh.x.toInt(), 16), Math.floorDiv(sh.y.toInt(), 16)])) { sh.dead = true; continue }
            if (sh.mine) {
                for (f in foes) if (f.dead <= 0 && f.awake) {
                    val (w, h) = when (f.kind) { 0 -> 12f to 16f; 1 -> 12f to 10f; else -> 12f to 8f }
                    if (sh.x in f.x..f.x + w && sh.y in f.y..f.y + h) { sh.dead = true; f.hp--; if (f.hp <= 0) { f.dead = 0.01f; f.hp = -99; booms.add(Boom(f.x, f.y)); kills++; host.tick() }; break }
                }
            } else if (inv <= 0 && sh.x in pl.x..pl.x + pl.bw && sh.y in pl.y..pl.y + pl.bh) { sh.dead = true; die("Shot"); return }
        }
        shots.removeAll { it.dead }
        foes.removeAll { it.hp == -99 && it.dead <= 0 || it.x < camX - 64 }
        booms.forEach { it.t += dt }; booms.removeAll { it.t > 0.4f }
        // The gate fires back
        if (camX + vw > gateCol * 16) {
            gateFire -= dt
            if (gateFire <= 0) {
                val a = atan2(pl.y - coreY, pl.x - coreX); shots.add(Shot(coreX - 4, coreY + 8, cos(a) * 95f, sin(a) * 95f, false))
                gateFire = (1.9f - level * 0.07f).coerceAtLeast(0.8f)
            }
        }
        camX = max(camX, (pl.x - vw * 0.35f)).coerceAtMost(max(0f, len * 16 - vw))
        host.status("${"♥".repeat(lives)} · down $kills" + if (camX + vw > gateCol * 16) " · core $coreHp" else "")
    }

    private fun hitCore() { coreHp--; host.tick(); booms.add(Boom(coreX + rnd.nextInt(10) - 5, coreY + rnd.nextInt(16))); if (coreHp <= 0) finishWin() }

    override fun world(c: Canvas) {
        parallax(c, camX, 0xFF3A1E3A.toInt(), 0xFF4A2A48.toInt())
        c.save(); c.translate(-camX * s, 0f)
        val t0 = max(0, (camX / 16).toInt() - 1); val t1 = min(len - 1, ((camX + vw) / 16).toInt() + 1)
        for (tx in t0..t1) for (ty in 0 until 14) {
            val sp = when (world[tx, ty]) { 1 -> Px.grass; 2 -> Px.dirt; 6 -> Px.metal; 10 -> Px.water1; else -> null } ?: continue
            Sprite.draw(c, sp, tx * 16f, ty * 16f + (if (world[tx, ty] == 10 && ty == 12) 3 + sin(clock * 3 + tx) * 1.5f else 0f), s)
        }
        // Core
        val blink = (clock * 6).toInt() % 2 == 0
        fill.color = if (blink) 0xFFFF5D8F.toInt() else 0xFFE84855.toInt(); c.drawRect(coreX * s, coreY * s, (coreX + 12) * s, (coreY + 16) * s, fill)
        fill.color = 0xFFF4F4F8.toInt(); c.drawRect((coreX + 4) * s, (coreY + 4) * s, (coreX + 8) * s, (coreY + 12) * s, fill)
        for (f in foes) {
            if (f.dead > 0 || !f.awake && f.x > camX + vw + 24) continue
            when (f.kind) {
                0 -> Sprite.draw(c, Px.soldier, f.x, f.y, s, f.dir > 0)
                1 -> Sprite.draw(c, Px.turret, f.x, f.y, s)
                else -> Sprite.draw(c, if ((clock * 8).toInt() % 2 == 0) Px.drone1 else Px.drone2, f.x, f.y, s)
            }
        }
        for (sh in shots) { fill.color = if (sh.mine) 0xFFFFD23F.toInt() else 0xFFFF5D8F.toInt(); c.drawRect((sh.x - 1.5f) * s, (sh.y - 1.5f) * s, (sh.x + 1.5f) * s, (sh.y + 1.5f) * s, fill) }
        booms.forEach { Sprite.draw(c, Px.puff, it.x + 2, it.y + 2, s * (1 + it.t * 2), alpha = (255 * (1 - it.t / 0.4f)).toInt().coerceIn(0, 255)) }
        if (inv <= 0 || (clock * 12).toInt() % 2 == 0) {
            val sp = if (!pl.ground) Px.rookJump else if (abs(pl.vx) > 1 && (walkT / 10).toInt() % 2 == 0) Px.rookRun2 else Px.rookRun1
            Sprite.draw(c, sp, pl.x - 1, pl.y - 1, s, facing < 0)
        }
        c.restore()
        hearts(c, lives)
        if (camX + vw > gateCol * 16) {
            fill.color = 0x66000000; c.drawRect((vw / 2 - 40) * s, 6 * s, (vw / 2 + 40) * s, 12 * s, fill)
            fill.color = 0xFFFF5D8F.toInt(); c.drawRect((vw / 2 - 40) * s, 6 * s, (vw / 2 - 40 + 80f * coreHp / coreMax) * s, 12 * s, fill)
        }
    }
}

// ======================================================================================================
// Star Blaster — vertical shooter
// ======================================================================================================
class StarBlasterGame(ctx: Context, level: Int, host: GameHost) : MovingGame(ctx, level, host, "blaster") {
    private val VW = 180f; private val VH = 320f
    private var s = 1f; private var ox = 0f; private var oy = 0f
    private var shipX = 90f; private var shipY = 280f
    private var lastX = 0f; private var lastY = 0f
    private var lives = 3; private var shield = false; private var guns = 1; private var inv = 0f; private var cool = 0f; private var clock = 0f
    private class Foe(val kind: Int, var x: Float, var y: Float, var hp: Int) { var t = 0f; var vx = 0f; var vy = 0f; var fire = 1.5f; var phase = 0f }
    private val foes = ArrayList<Foe>()
    private class Shot(var x: Float, var y: Float, val vx: Float, val vy: Float, val mine: Boolean) { var dead = false }
    private val shots = ArrayList<Shot>()
    private class Pow(var x: Float, var y: Float, val kind: Char)
    private val pows = ArrayList<Pow>()
    private class Boom(val x: Float, val y: Float, val big: Boolean) { var t = 0f }
    private val booms = ArrayList<Boom>()
    private val waves = (5 + level).coerceAtMost(16)
    private var wave = 0; private var waveDelay = 1.2f
    private val bossLevel = level % 5 == 0
    private var boss: Foe? = null; private var bossMax = 1
    private val stars = FloatArray(60) { (it * 7919 % 1000) / 1000f }

    init { host.status("Wave 0 of $waves · ♥♥♥") }

    override fun pause() { super.pause() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        s = min(w / VW, h / VH); ox = (w - VW * s) / 2; oy = (h - VH * s) / 2
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (startTap(e)) { lastX = e.x; lastY = e.y; invalidate(); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y }
            MotionEvent.ACTION_MOVE -> {
                // Relative drag: the ship moves as much as your finger, wherever you touch.
                shipX = (shipX + (e.x - lastX) / s * 1.15f).coerceIn(8f, VW - 8f); shipY = (shipY + (e.y - lastY) / s * 1.15f).coerceIn(40f, VH - 12f)
                lastX = e.x; lastY = e.y
            }
        }
        return true
    }

    private fun spawnWave() {
        wave++
        val kind = if (wave == waves && bossLevel) 9 else rnd.nextInt(min(5, 2 + level))
        when (kind) {
            0 -> for (i in 0 until 6) foes.add(Foe(0, 20f + i * 28f, -20f - i * 6, 1).apply { vy = 50f; phase = i.toFloat() })
            1 -> for (i in 0 until 5) foes.add(Foe(1, 90f + (i - 2) * 24f, -20f - abs(i - 2) * 18, 2).apply { vy = 60f })
            2 -> { val left = rnd.nextBoolean(); for (i in 0 until 8) foes.add(Foe(0, if (left) -10f - i * 18 else VW + 10 + i * 18, 60f, 1).apply { vx = if (left) 70f else -70f; phase = i * 0.5f }) }
            3 -> for (i in 0 until 8) foes.add(Foe(3, 10f + rnd.nextFloat() * (VW - 20), -20f - rnd.nextFloat() * 160, 2).apply { vy = 45f + rnd.nextFloat() * 40; vx = rnd.nextFloat() * 20 - 10 })
            4 -> for (i in 0 until 2) foes.add(Foe(2, 50f + i * 80f, -24f, 5 + level / 2).apply { vy = 22f })
            9 -> { val b = Foe(9, 90f, -40f, 60 + level * 6).apply { vy = 30f }; foes.add(b); boss = b; bossMax = b.hp }
        }
    }

    private fun hurt() {
        if (inv > 0) return
        if (shield) { shield = false; inv = 1f; host.thud(); return }
        lives--; host.thud(); booms.add(Boom(shipX, shipY, true)); guns = max(1, guns - 1)
        if (lives <= 0) { finishLose("Ship lost on wave $wave"); return }
        inv = 2f
    }

    override fun draw2(c: Canvas) {
        val dt = if (started && !paused && !over) dt() else 0f
        if (dt > 0) step(dt)
        c.drawColor(0xFF07081A.toInt())
        c.save(); c.translate(ox, oy); c.clipRect(0f, 0f, VW * s, VH * s)
        fill.color = 0xFF0C0E2A.toInt(); c.drawRect(0f, 0f, VW * s, VH * s, fill)
        for (i in stars.indices) {
            val sp = 18f + (i % 3) * 22f; val y = ((stars[i] * VH + clock * sp) % VH)
            fill.color = if (i % 3 == 2) 0xFFCFD5E0.toInt() else 0xFF5D6475.toInt()
            val x = ((i * 53) % 180).toFloat(); c.drawRect(x * s, y * s, (x + 1) * s, (y + (1 + i % 3)) * s, fill)
        }
        for (f in foes) {
            val sp = when (f.kind) { 0 -> Px.scout; 1 -> Px.fighter; 2 -> Px.tank; 3 -> Px.rock; else -> Px.tank }
            if (f.kind == 9) { val k = 3f; Sprite.draw(c, sp, (f.x - sp.w * k / 2) / k, (f.y - sp.h * k / 2) / k, s * k) }
            else Sprite.draw(c, sp, f.x - sp.w / 2f, f.y - sp.h / 2f, s)
        }
        for (pw in pows) Sprite.draw(c, if (pw.kind == 'P') Px.powP else Px.powS, pw.x - 4, pw.y - 4, s)
        for (sh in shots) { fill.color = if (sh.mine) 0xFF7FF0FF.toInt() else 0xFFFF5D8F.toInt(); if (sh.mine) c.drawRect((sh.x - 1) * s, (sh.y - 4) * s, (sh.x + 1) * s, (sh.y + 2) * s, fill) else c.drawCircle(sh.x * s, sh.y * s, 2f * s, fill) }
        booms.forEach { val k = if (it.big) 2.2f else 1.2f; Sprite.draw(c, Px.puff, it.x / (k + it.t * 2) - 4, it.y / (k + it.t * 2) - 4, s * (k + it.t * 2), alpha = (255 * (1 - it.t / 0.45f)).toInt().coerceIn(0, 255)) }
        if (lives > 0 && (inv <= 0 || (clock * 12).toInt() % 2 == 0)) {
            Sprite.draw(c, Px.ship, shipX - 7, shipY - 7, s)
            if (shield) { line.color = 0xAA7FF0FF.toInt(); line.strokeWidth = s; c.drawCircle(shipX * s, shipY * s, 12 * s, line) }
        }
        boss?.let { b -> if (b.hp > 0) { fill.color = 0x66000000; c.drawRect(30 * s, 6 * s, 150 * s, 11 * s, fill); fill.color = 0xFFFF5D8F.toInt(); c.drawRect(30 * s, 6 * s, (30 + 120f * b.hp / bossMax) * s, 11 * s, fill) } }
        for (i in 0 until lives) Sprite.draw(c, Px.heart, 6f + i * 10f, VH - 12f, s)
        c.restore()
        if (!started) overlay(c, "Tap to start · drag to fly") else if (paused) overlay(c, "Paused · tap to go on")
    }

    private fun step(dt: Float) {
        clock += dt; inv -= dt
        // Waves
        if (foes.isEmpty()) { waveDelay -= dt; if (waveDelay <= 0) { if (wave >= waves) { finishWin(); return }; spawnWave(); waveDelay = 1.4f } }
        // Ship fires by itself
        cool -= dt
        if (cool <= 0 && lives > 0) {
            when (guns) { 1 -> shots.add(Shot(shipX, shipY - 8, 0f, -260f, true))
                2 -> { shots.add(Shot(shipX - 4, shipY - 6, 0f, -260f, true)); shots.add(Shot(shipX + 4, shipY - 6, 0f, -260f, true)) }
                else -> { shots.add(Shot(shipX, shipY - 8, 0f, -260f, true)); shots.add(Shot(shipX - 5, shipY - 5, -50f, -250f, true)); shots.add(Shot(shipX + 5, shipY - 5, 50f, -250f, true)) } }
            cool = 0.15f
        }
        for (f in foes) {
            f.t += dt
            when (f.kind) {
                0 -> { if (f.vx != 0f) { f.x += f.vx * dt; f.y = 60f + sin(f.t * 3 + f.phase) * 30f } else { f.y += f.vy * dt; if (f.y > 70) { f.vy = 0f; f.x += sin(f.t * 2 + f.phase) * 40f * dt } } }
                1 -> { f.y += f.vy * dt; if (f.y > 110 && f.vx == 0f) { f.vx = if (shipX < f.x) -40f else 40f; f.vy = 120f }; f.x += f.vx * dt }
                2 -> { f.y = min(f.y + f.vy * dt, 80f); f.x += sin(f.t) * 20f * dt }
                3 -> { f.x += f.vx * dt; f.y += f.vy * dt }
                9 -> { f.y = min(f.y + f.vy * dt, 60f); f.x = 90f + sin(f.t * 0.8f) * 50f }
            }
            if (f.kind != 3 && f.y > 0) {
                f.fire -= dt
                val rate = when (f.kind) { 0 -> 3.5f - level * 0.12f; 1 -> 2.2f; 2 -> 1.6f; 9 -> 1.1f; else -> 99f }.coerceAtLeast(0.8f)
                if (f.fire <= 0 && (f.kind != 0 || level >= 2)) {
                    f.fire = rate + rnd.nextFloat()
                    if (f.kind == 9) { for (k in -2..2) { val a = Math.PI / 2 + k * 0.28; shots.add(Shot(f.x, f.y + 14, (cos(a) * 85).toFloat(), (sin(a) * 85).toFloat(), false)) } }
                    else { val a = atan2(shipY - f.y, shipX - f.x); val sp = 95f + level * 2; shots.add(Shot(f.x, f.y + 4, cos(a) * sp, sin(a) * sp, false)) }
                }
            }
            if (lives > 0 && abs(f.x - shipX) < (if (f.kind == 9) 26 else 9) && abs(f.y - shipY) < (if (f.kind == 9) 20 else 8)) { hurt(); if (f.kind != 9) f.hp = 0 }
        }
        for (sh in shots) {
            sh.x += sh.vx * dt; sh.y += sh.vy * dt
            if (sh.y < -10 || sh.y > VH + 10 || sh.x < -10 || sh.x > VW + 10) { sh.dead = true; continue }
            if (sh.mine) { for (f in foes) if (f.hp > 0) { val r = if (f.kind == 9) 24f else 7f; if (abs(sh.x - f.x) < r && abs(sh.y - f.y) < r) { f.hp--; sh.dead = true; if (f.hp <= 0) kill(f); break } } }
            else if (lives > 0 && hypot(sh.x - shipX, sh.y - shipY) < 4.5f) { sh.dead = true; hurt() }
        }
        shots.removeAll { it.dead }
        for (pw in pows) { pw.y += 40 * dt; if (abs(pw.x - shipX) < 9 && abs(pw.y - shipY) < 9) { if (pw.kind == 'P') guns = min(3, guns + 1) else shield = true; pw.y = 999f; host.tick() } }
        pows.removeAll { it.y > VH + 10 }
        foes.removeAll { it.hp <= 0 || it.y > VH + 30 || it.x < -60 || it.x > VW + 60 && it.vx > 0 }
        booms.forEach { it.t += dt }; booms.removeAll { it.t > 0.45f }
        if (boss != null && boss!!.hp <= 0) boss = null
        host.status("Wave $wave of $waves · ${"♥".repeat(max(0, lives))}" + (if (guns > 1) " · guns $guns" else "") + if (shield) " · shield" else "")
    }

    private fun kill(f: Foe) {
        booms.add(Boom(f.x, f.y, f.kind == 9 || f.kind == 2)); host.tick()
        if (f.kind != 3 && rnd.nextFloat() < 0.1f) pows.add(Pow(f.x, f.y, if (rnd.nextBoolean()) 'P' else 'S'))
    }
}
