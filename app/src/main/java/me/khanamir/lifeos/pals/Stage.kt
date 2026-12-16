package me.khanamir.lifeos.pals

import java.util.Random
import kotlin.random.asKotlinRandom

/**
 * Directs the characters when there's more than one on the page. Every so often two of them walk up to each
 * other and play a scripted episode: a short story with a start, a middle and an end (a joke with its set-up
 * and punchline, a challenge that turns into a play-fight and a truce, a magic trick, bedtime at night...).
 * Lines take turns, each waits for the reply, and actions match the words. Episodes fit the time of day,
 * the music and who's in them, and recent ones aren't repeated. Pure logic, no Android, so it's testable.
 */
class Stage(private val rnd: Random) {
    /** Floating marks such as 💥 or 🎵, drawn by the page. */
    class Effect(val text: String, val x: Float, val y: Float, val at: Float, val until: Float)
    val effects = ArrayList<Effect>()
    var scene: Scene? = null; private set
    private val kr = rnd.asKotlinRandom()
    private var nextScene = 4f
    private var nextThought = 12f
    private var nextNote = 0f
    private val recent = ArrayDeque<String>()
    /** Clock for lines like "What time is it?"; the page sets these. */
    var clock: () -> String = { "" }
    var hour: () -> Int = { 12 }

    fun step(t: Float, pals: List<Pal>, music: Boolean, night: Boolean) {
        for (p in pals) p.social = pals.size > 1
        scene?.let { sc -> if (!sc.step(t, pals)) { sc.end(); scene = null; nextScene = t + 7f + rnd.nextFloat() * 8f } }
        val free = pals.filter { it.scene == null && (it.s == Pal.S.IDLE || it.s == Pal.S.WALK) }
        if (scene == null && t >= nextScene && free.size >= 2) {
            val two = free.shuffled(kr).take(2)
            scene = build(two[0], two[1], music)
            if (scene == null) nextScene = t + 3f
        }
        // Thinking out loud is for a character on its own, so it never interrupts a conversation.
        if (pals.size == 1 && t >= nextThought) {
            nextThought = t + 16f + rnd.nextFloat() * 14f
            pals[0].takeIf { it.bubble == null && !it.busy }?.say(t, thought(music, night), 2.6f, 2)
        }
        if (music && t >= nextNote) {
            nextNote = t + 0.9f
            pals.filter { it.clip == "dance" }.forEach { effects.add(Effect(if (rnd.nextBoolean()) "♪" else "♫", it.x + (rnd.nextFloat() - 0.5f) * it.stand * 0.8f, it.feet - it.stand * 1.05f, t, t + 1.6f)) }
        }
        for (p in pals) p.bubble?.let { if (t > it.until) p.bubble = null }
        effects.removeAll { t > it.until }
    }

    /** Stops the scene (a character was picked up, removed, or the page left). */
    fun cancel() { scene?.end(); scene = null }

    // ---------------------------------------------------------------- Scene machinery
    /** A scene is a list of steps run in order; each starts, then is done when its condition holds. */
    inner class Scene(val a: Pal, val b: Pal, val kind: String) {
        private val steps = ArrayList<Pair<(Float) -> Unit, (Float) -> Boolean>>()
        private var i = -1; private var stepAt = 0f
        init { a.scene = this; b.scene = this }
        fun add(start: (Float) -> Unit, done: (Float) -> Boolean) { steps.add(start to done) }
        fun step(t: Float, pals: List<Pal>): Boolean {
            if (a !in pals || b !in pals || a.s == Pal.S.HELD || b.s == Pal.S.HELD) return false
            if (i >= 0 && !(steps[i].second(t) || t - stepAt > 10f)) return true
            i++
            if (i >= steps.size) return false
            stepAt = t; steps[i].first(t)
            return true
        }
        fun end() { for (p in listOf(a, b)) if (p.scene === this) { p.scene = null; if (p.s == Pal.S.WALK || p.s == Pal.S.RUN) p.idle(0f) } }
        val since get() = stepAt
        fun other(p: Pal) = if (p === a) b else a
    }

    private fun idleNow(p: Pal) = p.s == Pal.S.IDLE || p.s == Pal.S.SITTING || p.s == Pal.S.LYING

    // ---------------------------------------------------------------- Beats (what an episode is made of)
    private fun Scene.meet() {
        add({ t ->
            val gap = (a.stand * a.def.size.coerceAtLeast(0.8f) + b.stand * b.def.size.coerceAtLeast(0.8f)) * 0.45f +
                (if (a.def.id == "fox" || b.def.id == "fox") a.stand * 0.3f else 0f)
            val lo = minOf(a.stand, b.stand); val w = a.width
            val mid = ((a.x + b.x) / 2).coerceIn(lo * 0.5f + gap / 2, w - lo * 0.5f - gap / 2)
            val (l, r) = if (a.x <= b.x) a to b else b to a
            l.walkTo(t, mid - gap / 2, run = false); r.walkTo(t, mid + gap / 2, run = false)
        }, { idleNow(a) && idleNow(b) })
        faceEachOther()
    }
    private fun Scene.faceEachOther() = add({ _ -> a.face(b.x); b.face(a.x) }, { true })

    /** [p] says [text] (typing dots first), doing [act] while saying it. The other's bubble clears so one speaks at a time. */
    private fun Scene.say(p: Pal, text: String, act: String? = null, kind: Int = 0) {
        val dur = (1.5f + text.length * 0.065f).coerceAtMost(5f)
        add({ t -> other(p).bubble?.let { other(p).bubble = Pal.Bubble(it.text, it.at, minOf(it.until, t + 0.25f), it.kind) }; p.say(t, "…", 0.5f, 3) }, { t -> t - since > 0.45f })
        add({ t -> p.say(t, text, dur, kind); act?.let { doAct(p, it, t) } }, { t -> t - since > dur * 0.85f && (act == null || idleNow(p) || t - since > dur) })
    }
    private fun Scene.act(p: Pal, act: String) = add({ t -> doAct(p, act, t) }, { t -> idleNow(p) && t - since > 0.3f })
    private fun Scene.both(act: String) = add({ t -> doAct(a, act, t); doAct(b, act, t) }, { t -> idleNow(a) && idleNow(b) && t - since > 0.3f })
    private fun Scene.pause(d: Float) = add({ }, { t -> t - since > d })
    private fun Scene.attack(att: Pal, line: String, ouch: String) {
        add({ t ->
            val def = other(att); att.face(def.x); def.face(att.x)
            val m = attackMove(att)
            if (m != null) att.move(t, m, quiet = true, loops = 1f) else { att.hop(t); att.vx = (if (def.x > att.x) 1f else -1f) * att.stand * 1.2f }
            att.say(t, line, 1.4f, 1)
        }, { t -> t - since > 0.45f })
        add({ t ->
            val def = other(att); val dir = if (def.x > att.x) 1f else -1f
            def.knock(t, dir)
            effects.add(Effect("💥", (att.x + def.x) / 2, def.feet - def.stand * 0.6f, t, t + 0.9f))
            def.say(t, ouch, 1.5f, 1)
        }, { t -> idleNow(att) && idleNow(other(att)) && t - since > 0.6f })
        faceEachOther()
    }
    /** Both run to the far side; whoever arrives first says [win], the other [lose]. */
    private fun Scene.race(win: String, lose: String) {
        var winner: Pal? = null
        add({ t ->
            val goRight = a.x < a.width / 2
            val target = if (goRight) a.width - a.stand * 0.6f else a.stand * 0.6f
            val off = if (goRight) -a.stand * 0.55f else a.stand * 0.55f
            val first = if (rnd.nextBoolean()) a else b
            first.walkTo(t, target, run = first.def.has("run")); other(first).walkTo(t, target + off, run = other(first).def.has("run"))
        }, { idleNow(a) || idleNow(b) })
        add({ t ->
            val w = if (idleNow(a)) a else b; winner = w
            w.say(t, win, 2.2f, 1); nod(w)?.let { w.move(t, it, quiet = true, loops = 1f) }
            effects.add(Effect("🏁", w.x, w.feet - w.stand * 1.3f, t, t + 1.5f))
        }, { idleNow(a) && idleNow(b) })
        add({ t -> val l = other(winner ?: a); a.face(b.x); b.face(a.x); l.say(t, lose, 2.2f) }, { t -> t - since > 1.8f })
    }
    /** [runner] dashes off, [chaser] follows and catches up. */
    private fun Scene.chase(runner: Pal, chaser: Pal) {
        add({ t ->
            val away = if (runner.x < runner.width / 2) runner.width - runner.stand * 0.7f else runner.stand * 0.7f
            runner.walkTo(t, away, run = runner.def.has("run"))
        }, { t -> t - since > 0.6f })
        add({ t -> chaser.say(t, "Hey! Come back! 😆", 1.6f, 1); chaser.walkTo(t, runner.x + (if (runner.x > chaser.x) -1f else 1f) * runner.stand * 0.5f, run = chaser.def.has("run")) },
            { idleNow(a) && idleNow(b) })
        add({ t -> chaser.walkTo(t, runner.x + (if (runner.x > chaser.x) -1f else 1f) * runner.stand * 0.5f, run = false) }, { idleNow(chaser) })
        faceEachOther()
    }

    /** Named actions, each mapped to whichever clip this character has. */
    private fun doAct(p: Pal, act: String, t: Float) {
        val clip = when (act) {
            "wave" -> first(p, "wave", "cheer", "emote1", "interact")
            "nod" -> nod(p)
            "shake" -> first(p, "no")
            "cheer" -> first(p, "cheer", "thumbs", "emote2", "dance")
            "show" -> showMove(p)
            "point" -> first(p, "interact", "punch", "wave")
            "dance" -> first(p, "dance", "cheer", "emote1")
            "sit" -> { if (p.def.has("sitdown")) { p.sitDown(t); return }; null }
            "lie" -> { if (p.def.has("liedown")) { p.lieDown(t); return }; if (p.def.has("sitdown")) { p.sitDown(t); return }; null }
            "jump" -> { p.hop(t); return }
            "hurt" -> first(p, "hit")
            else -> null
        }
        if (clip != null) p.move(t, clip, quiet = true, loops = if (act == "dance") 2f else 1f)
        else if (act == "cheer" || act == "dance") p.hop(t)
    }
    private fun first(p: Pal, vararg c: String) = c.firstOrNull { p.def.has(it) }
    private fun attackMove(p: Pal) = first(p, "punch", "kick", "spell", "interact", "emote2")
    private fun showMove(p: Pal) = first(p, "spell", "dance", "emote1", "emote2", "kick", "punch", "cheer")
    private fun nod(p: Pal) = first(p, "yes", "thumbs", "cheer", "emote1")
    private fun <T> pick(l: List<T>) = l[rnd.nextInt(l.size)]

    // ---------------------------------------------------------------- Episodes
    /** One scripted story. [fits] says whether it suits these two (in this order) right now. */
    private class Episode(val id: String, val weight: Float, val fits: (Pal, Pal, Ctx) -> Boolean, val play: Stage.(Scene, Pal, Pal) -> Unit)
    private class Ctx(val music: Boolean, val hour: Int) {
        val night get() = hour >= 22 || hour < 5
        val morning get() = hour in 5..10
    }

    private fun name(p: Pal) = p.def.name
    private fun robotic(p: Pal) = p.def.id == "robot" || p.def.id == "bot"
    private fun talks(p: Pal) = p.def.id != "fox"

    private val episodes: List<Episode> = listOf(
        Episode("hello", 1f, { a, b, _ -> talks(a) && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Hi! I'm ${name(a)} 👋", "wave")
            s.say(b, "Nice to meet you, ${name(a)}! I'm ${name(b)}.", "wave")
            s.say(a, "Want to hang out?")
            s.say(b, "Sure! 😊", "nod")
        },
        Episode("hungry", 1f, { a, b, _ -> talks(a) && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "I'm hungry 🍕")
            s.say(b, "You just ate!", "shake")
            s.say(a, "That was a snack.")
            s.say(b, "…fine. Pizza?")
            s.say(a, "PIZZA! 🎉", "cheer", 1)
        },
        Episode("joke", 1.2f, { a, b, _ -> talks(a) && talks(b) }) { s, a, b ->
            val (q, punch) = pick(listOf(
                "Why did the phone wear glasses?" to "It lost its contacts! 📱",
                "What do you call a sleeping dinosaur?" to "A dino-snore! 🦖",
                "Why was the maths book sad?" to "Too many problems 📕",
                "What has keys but can't open locks?" to "A keyboard! ⌨️"))
            s.meet()
            s.say(a, "Want to hear a joke?")
            s.say(b, "Go on…", "nod")
            s.say(a, q)
            s.say(b, "Hmm… I don't know. Why? 🤔")
            s.say(a, punch, "cheer")
            if (rnd.nextBoolean()) s.say(b, "😂 Good one!", "cheer") else s.say(b, "That was terrible 🙄", "shake")
        },
        Episode("challenge", 1.1f, { a, _, _ -> talks(a) }) { s, a, b ->
            s.meet()
            s.say(a, "Bet I'm stronger than you 💪", "point")
            s.say(b, if (talks(b)) "Prove it!" else "Grrr… yip! 🦊", null, 1)
            s.attack(a, "Hi-yah!", if (talks(b)) "Oof!" else "Yelp! 🦊")
            s.say(b, if (talks(b)) "My turn!" else "Yip yip!", null, 1)
            s.attack(b, "Take that!", "Ow ow 😵")
            s.say(a, "Okay, okay… a tie? 🤝")
            s.say(b, if (talks(b)) "A tie. Good match!" else "Yip! 🦊", "nod")
        },
        Episode("magic", 1.4f, { a, b, _ -> a.def.id == "mage" && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Want to see a magic trick? ✨")
            s.say(b, "Yes, please!", "nod")
            s.say(a, "Abracadabra…", "show", 1)
            s.add({ t -> effects.add(Effect("✨", b.x, b.feet - b.stand * 1.2f, t, t + 1.4f)); effects.add(Effect("🐸", b.x + b.stand * 0.3f, b.feet - b.stand * 0.9f, t + 0.3f, t + 1.6f)) }, { t -> t - s.since > 0.6f })
            s.say(b, "Did I just turn into a frog?! 🐸", "hurt")
            s.say(a, "Only for a second 😇")
            s.say(b, "Do it again! 👏", "cheer")
        },
        Episode("newmove", 1f, { a, _, _ -> talks(a) }) { s, a, b ->
            s.meet()
            s.say(a, "I learned a new move!")
            s.say(b, if (talks(b)) "Show me!" else "Yip? 🦊", "nod")
            s.act(a, "show")
            s.say(a, "Ta-da! ✨")
            if (talks(b)) { s.say(b, "Whoa! Teach me!", "cheer"); s.say(a, "Practise every day 😎", "nod") } else s.act(b, "jump")
        },
        Episode("race", 0.9f, { a, _, _ -> talks(a) }) { s, a, b ->
            s.meet()
            s.say(a, "Race you to the other side! 🏁", "point")
            s.say(b, if (talks(b)) "Ready… set…" else "Yip!")
            s.say(a, "GO!", null, 1)
            s.race("I win! 🏆", if (talks(b)) "Rematch tomorrow! 😤" else "Yip! 🦊")
        },
        Episode("tag", 0.8f, { a, _, _ -> talks(a) }) { s, a, b ->
            s.meet()
            s.say(a, "Tag! You're it! 👉", "point", 1)
            s.chase(a, b)
            s.say(b, if (talks(b)) "Got you! 😆" else "Yip yip! 🦊", "cheer", 1)
            s.say(a, "Noooo! Okay, I'm it.")
        },
        Episode("spot", 0.8f, { a, b, _ -> talks(a) && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Hey, you're standing in my spot!", "point")
            s.say(b, "No way, I was here first! 😤", "shake")
            s.say(a, "Hmph! 😤")
            s.pause(1.2f)
            s.say(b, "…sorry. Share it?")
            s.say(a, "Okay. Friends? 🤝", "nod")
            s.say(b, "Friends! 😊", "cheer")
        },
        Episode("lost", 0.8f, { a, b, _ -> talks(a) && talks(b) }) { s, a, b ->
            val thing = when (a.def.id) { "knight" -> "sword ⚔️"; "mage" -> "wand 🪄"; "rogue" -> "dagger 🗡️"; "barbarian" -> "axe 🪓"; "cubey" -> "antenna 📡"; else -> "hat 🎩" }
            s.meet()
            s.say(a, "Have you seen my $thing?")
            s.say(b, "Hmm… did you check your pocket?")
            s.say(a, "Not there! 😟", "shake")
            s.say(b, "Wait… it's right behind you 😄", "point")
            s.say(a, "Oh! Thank you! 🙏", "cheer")
        },
        Episode("scan", 1.3f, { a, b, _ -> robotic(a) && !robotic(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Beep. Scanning ${name(b)}… 🤖")
            s.say(b, if (talks(b)) "Uh… what are you doing?" else "Yip?! 🦊", "hurt")
            s.say(a, "Scan complete: 100% awesome ✅", "nod")
            s.say(b, if (talks(b)) "Aww, thanks! 😊" else "Yip! 🦊", "cheer")
        },
        Episode("robots", 1.5f, { a, b, _ -> robotic(a) && robotic(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Beep boop? 🤖")
            s.say(b, "Boop beep! 🤖", "nod")
            s.say(a, "Battery check: 100% ⚡")
            s.say(b, "Mine's 99%. Show-off.", "shake")
            s.say(a, "Robot dance? 🕺")
            s.both("dance")
        },
        Episode("bones", 1.4f, { a, b, _ -> a.def.id == "skeleton" && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Why didn't the skeleton go to the party? 💀")
            s.say(b, "Why?")
            s.say(a, "He had no BODY to go with!", "cheer")
            s.say(b, "Ba-dum-tss 🥁", "shake")
        },
        Episode("fox", 1.4f, { a, b, _ -> a.def.id == "fox" && talks(b) }) { s, a, b ->
            s.meet()
            s.say(b, "Aww, who's a good fox? 🦊")
            s.act(a, "jump")
            s.say(a, "Yip yip! 🦊")
            s.say(b, "Want to play chase?")
            s.chase(a, b)
            s.say(b, "You're too fast! 😆")
        },
        Episode("loud", 1.3f, { a, b, _ -> a.def.id == "barbarian" && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "RAAAAH! 💪", "cheer", 1)
            s.say(b, "Inside voice, please 🙉", "shake")
            s.say(a, "…raaah. 🤏")
            s.say(b, "Much better 😄", "nod")
        },
        Episode("stars", 1.6f, { a, b, c -> c.night && talks(a) && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Look at all those stars ✨")
            s.say(b, "So beautiful…")
            s.say(a, "Let's sit and watch for a bit.")
            s.both("sit")
            s.say(b, "Peaceful 😌")
        },
        Episode("bedtime", 2f, { a, _, c -> c.night && talks(a) }) { s, a, b ->
            s.meet()
            s.say(a, "*yawn* I'm so sleepy 🥱")
            s.say(b, if (talks(b)) "It's really late. Let's rest." else "Yip… 🦊")
            s.say(a, "Good night, ${name(b)} 🌙", "wave")
            if (talks(b)) s.say(b, "Good night! 😴", "wave")
            s.both("lie")
            s.add({ t -> a.say(t, "Zzz…", 3f, 2) }, { t -> t - s.since > 2.5f })
        },
        Episode("morning", 1.6f, { a, b, c -> c.morning && talks(a) && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Good morning! ☀️", "wave")
            s.say(b, "Morning! Did you sleep well?")
            s.say(a, "Like a rock 😴")
            s.say(b, "Let's stretch! One, two…", "jump")
            s.act(a, "jump")
            s.say(a, "…three! Ready for the day 💪", "cheer")
        },
        Episode("time", 0.7f, { a, b, _ -> talks(a) && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "What time is it?")
            s.say(b, "It's ${clock()} ⏰")
            s.say(a, if (hour() >= 22 || hour() < 5) "So late! We should sleep 🌙" else "Already?! Time flies 😮", "shake")
        },
        Episode("dance", 3f, { a, _, c -> c.music && talks(a) }) { s, a, b ->
            s.meet()
            s.say(a, "Hear that? 🎵")
            s.say(b, if (talks(b)) "I love this song!" else "Yip! 🎵", "nod")
            s.say(a, "Dance with me! 💃")
            s.both("dance")
            s.say(b, if (talks(b)) "That was fun! 🎶" else "Yip yip! 🦊", "cheer")
        },
        Episode("secret", 0.8f, { a, b, _ -> talks(a) && talks(b) }) { s, a, b ->
            s.meet()
            s.say(a, "Psst… can you keep a secret? 🤫")
            s.say(b, "Of course!", "nod")
            s.say(a, "This phone's owner is really cool 😎")
            s.say(b, "Everyone knows that! 😄", "cheer")
        },
    )

    private fun build(x: Pal, y: Pal, music: Boolean): Scene? {
        val c = Ctx(music, hour())
        // Each episode in either order of the two; recent ones are skipped.
        val options = ArrayList<Triple<Episode, Pal, Pal>>()
        for (e in episodes) {
            if (e.id in recent) continue
            if (e.fits(x, y, c)) options.add(Triple(e, x, y))
            if (e.fits(y, x, c)) options.add(Triple(e, y, x))
        }
        if (options.isEmpty()) { recent.clear(); return null }
        var r = rnd.nextFloat() * options.sumOf { it.first.weight.toDouble() }.toFloat()
        val (e, a, b) = options.firstOrNull { r -= it.first.weight; r <= 0f } ?: options.last()
        recent.addLast(e.id); while (recent.size > 9) recent.removeFirst()
        val s = Scene(a, b, e.id)
        e.play(this, s, a, b)
        return s
    }

    private fun thought(music: Boolean, night: Boolean) = when {
        music -> pick(listOf("🎵", "♪ la la la", "Good song 🎧"))
        night -> pick(listOf("Zzz…", "🌙", "So sleepy…"))
        else -> pick(listOf("🤔", "Hmm…", "🍕?", "Nice wallpaper", "I wish I had a friend here…", "✨"))
    }
}
