package me.khanamir.lifeos.pals

import java.util.Random
import kotlin.random.asKotlinRandom

/**
 * Directs the characters on the page when there's more than one: every so often two free characters walk up
 * to each other and act out a little scene (a chat, a play-fight, show-and-tell, a race), with speech
 * bubbles. A character on its own now and then thinks out loud. Pure logic, no Android, so it's testable.
 */
class Stage(private val rnd: Random) {
    private val kr = rnd.asKotlinRandom()
    /** Floating marks such as 💥 or 🎵, drawn by the page. */
    class Effect(val text: String, val x: Float, val y: Float, val at: Float, val until: Float)
    val effects = ArrayList<Effect>()
    var scene: Scene? = null; private set
    private var nextScene = 3f
    private var nextThought = 8f
    private var nextNote = 0f

    fun step(t: Float, pals: List<Pal>, music: Boolean, night: Boolean) {
        scene?.let { sc -> if (!sc.step(t, pals)) { sc.end(); scene = null; nextScene = t + 6f + rnd.nextFloat() * 8f } }
        val free = pals.filter { it.scene == null && (it.s == Pal.S.IDLE || it.s == Pal.S.WALK) }
        if (scene == null && t >= nextScene && free.size >= 2) {
            val two = free.shuffled(kr).take(2)
            scene = build(two[0], two[1], t, music, night)
        }
        // On their own: a thought now and then, and notes while music plays.
        if (t >= nextThought) {
            nextThought = t + 14f + rnd.nextFloat() * 14f
            free.filter { it.bubble == null }.randomOrNull(kr)?.let { it.say(t, thought(it, music, night), 2.6f, 2) }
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

    // ---- Scenes ----
    /** A scene is a list of steps run in order; each starts, then is done when its condition holds. */
    inner class Scene(val a: Pal, val b: Pal, val kind: String) {
        private val steps = ArrayList<Pair<(Float) -> Unit, (Float) -> Boolean>>()
        private var i = -1; private var stepAt = 0f
        init { a.scene = this; b.scene = this }
        fun add(start: (Float) -> Unit, done: (Float) -> Boolean) { steps.add(start to done) }
        fun step(t: Float, pals: List<Pal>): Boolean {
            if (a !in pals || b !in pals || a.s == Pal.S.HELD || b.s == Pal.S.HELD) return false
            if (i >= 0 && !(steps[i].second(t) || t - stepAt > 9f)) return true
            i++
            if (i >= steps.size) return false
            stepAt = t; steps[i].first(t)
            return true
        }
        fun end() {
            for (p in listOf(a, b)) if (p.scene === this) { p.scene = null; if (p.s == Pal.S.WALK || p.s == Pal.S.RUN) p.idle(0f) }
        }
        // Building blocks
        fun meet() {
            add({ t ->
                val gap = (a.stand * a.def.size.coerceAtLeast(0.8f) + b.stand * b.def.size.coerceAtLeast(0.8f)) * 0.42f +
                    (if (a.def.id == "fox" || b.def.id == "fox") a.stand * 0.25f else 0f)
                val lo = minOf(a.stand, b.stand); val w = a.width
                val mid = ((a.x + b.x) / 2).coerceIn(lo * 0.5f + gap / 2, w - lo * 0.5f - gap / 2)
                val (l, r) = if (a.x <= b.x) a to b else b to a
                l.walkTo(t, mid - gap / 2, run = false); r.walkTo(t, mid + gap / 2, run = false)
            }, { idleNow(a) && idleNow(b) })
            add({ _ -> a.face(b.x); b.face(a.x) }, { true })
        }
        fun say(p: Pal, text: String, kind: Int = 0, gesture: String? = null) {
            val dur = 1.3f + text.length * 0.06f
            add({ t -> p.say(t, "…", 0.55f, 3) }, { t -> t - stepAt > 0.5f })                    // typing dots first
            add({ t -> p.say(t, text, dur, kind); gesture?.let { g -> if (p.def.has(g)) p.move(t, g, quiet = true, loops = 1f) } }, { t -> t - stepAt > dur * 0.8f })
        }
        fun react(p: Pal, text: String, kind: Int = 0) {
            val dur = 1.2f + text.length * 0.06f
            add({ t -> p.say(t, text, dur, kind) }, { t -> t - stepAt > dur * 0.75f })
        }
        fun act(p: Pal, clip: String, loops: Float = 1f) {
            add({ t -> if (p.def.has(clip)) p.move(t, clip, quiet = true, loops = loops) else p.hop(t) }, { idleNow(p) })
        }
        fun attack(att: Pal, def: Pal) {
            add({ t ->
                att.face(def.x)
                val m = attackMove(att)
                if (m != null) att.move(t, m, quiet = true, loops = 1f) else { att.hop(t); att.vx = (if (def.x > att.x) 1f else -1f) * att.stand * 1.2f }
                att.say(t, pick(listOf("Hya!", "Take that!", "Pow!", "En garde!", "Hi-yah!", "Boop!")), 1.1f, 1)
            }, { t -> t - stepAt > 0.45f })
            add({ t ->
                val dir = if (def.x > att.x) 1f else -1f
                def.knock(t, dir)
                effects.add(Effect(pick(listOf("💥", "✨", "⭐")), (att.x + def.x) / 2, def.feet - def.stand * 0.6f, t, t + 0.9f))
                def.say(t, pick(listOf("Oof!", "Ow ow 😵", "Hey!", "Not fair!", "Eek!")), 1.2f, 1)
            }, { idleNow(att) && idleNow(def) })
            add({ _ -> att.face(def.x); def.face(att.x) }, { true })
        }
        fun pause(d: Float) = add({ }, { t -> t - stepAt > d })
    }

    private fun idleNow(p: Pal) = p.s == Pal.S.IDLE || p.s == Pal.S.SITTING || p.s == Pal.S.LYING

    private fun attackMove(p: Pal) = listOf("punch", "kick", "spell", "interact", "emote2").firstOrNull { p.def.has(it) }
    private fun showMove(p: Pal) = listOf("dance", "spell", "emote1", "emote2", "cheer", "thumbs", "kick", "punch").filter { p.def.has(it) }.randomOrNull(kr)
    private fun nod(p: Pal) = listOf("yes", "thumbs", "cheer", "emote1").firstOrNull { p.def.has(it) }
    private fun wave(p: Pal) = listOf("wave", "cheer", "emote1", "interact").firstOrNull { p.def.has(it) }
    private fun <T> pick(l: List<T>) = l[rnd.nextInt(l.size)]

    private fun build(a: Pal, b: Pal, t: Float, music: Boolean, night: Boolean): Scene {
        val r = rnd.nextFloat()
        val kind = when {
            music && r < 0.45f -> "dance"
            r < 0.42f -> "chat"
            r < 0.67f -> "fight"
            r < 0.87f -> "show"
            else -> "race"
        }
        val s = Scene(a, b, kind)
        when (kind) {
            "chat" -> {
                s.meet()
                val (q, ans) = chatLine(a, b, night)
                s.say(a, q, gesture = wave(a))
                s.say(b, ans, gesture = nod(b))
                if (rnd.nextFloat() < 0.6f) { val (q2, a2) = followUp(); s.say(a, q2); s.say(b, a2, gesture = nod(b)) }
                s.pause(0.4f)
            }
            "fight" -> {
                s.meet()
                s.react(a, pick(listOf("Wanna fight? 😤", "En garde!", "Bet you can't dodge this", "Training time!")), 1)
                s.react(b, pick(listOf("Bring it on!", "Oh, it's on 😏", "You'll regret this", "Ready!")), 1)
                s.attack(a, b)
                s.attack(b, a)
                if (rnd.nextFloat() < 0.5f) s.attack(a, b)
                s.react(a, pick(listOf("GG 🤝", "Rematch?", "I let you win", "Truce?")))
                s.react(b, pick(listOf("GG 🤝", "Any time!", "Ow… good one", "Deal 😄")))
            }
            "show" -> {
                s.meet()
                s.react(a, pick(listOf("Watch this!", "Check this out 😎", "New move!", "Look what I learned")))
                s.act(a, showMove(a) ?: "air", loops = 1.5f)
                s.react(a, pick(listOf("Ta-da! ✨", "How was that?", "Pretty cool, right?")))
                s.react(b, pick(listOf("Woah! 👏", "Teach me!", "Show-off 🙄", "Again! Again!", "10 out of 10")), if (rnd.nextBoolean()) 1 else 0)
                nod(b)?.let { s.act(b, it) }
            }
            "race" -> {
                s.meet()
                s.react(a, "Race you! 🏁", 1)
                s.react(b, pick(listOf("You're on!", "Ready… go!")), 1)
                s.add({ tt ->
                    val target = if (a.x < a.width / 2) a.width - a.stand * 0.6f else a.stand * 0.6f
                    a.walkTo(tt, target, run = a.def.has("run")); b.walkTo(tt, target + (if (target > a.width / 2) -a.stand * 0.5f else a.stand * 0.5f), run = b.def.has("run"))
                }, { idleNow(a) || idleNow(b) })
                s.add({ tt ->
                    val w = if (idleNow(a)) a else b; val l = if (w === a) b else a
                    w.say(tt, pick(listOf("I win! 🏆", "First! 🥇", "Too easy 😎")), 2f, 1); nod(w)?.let { w.move(tt, it, quiet = true, loops = 1f) }
                    effects.add(Effect("🏁", w.x, w.feet - w.stand * 1.3f, tt, tt + 1.5f))
                    if (l.s != Pal.S.WALK && l.s != Pal.S.RUN) l.say(tt, "No fair! 😤", 1.8f)
                }, { idleNow(a) && idleNow(b) })
                s.add({ tt -> val l = if (a.bubble?.text?.contains("fair") == true) a else b; if (l.bubble == null) l.say(tt, pick(listOf("Rematch!", "You were lucky", "Phew… 😮‍💨")), 1.8f) }, { true })
                s.pause(1.2f)
            }
            else -> {   // dance together
                s.meet()
                s.react(a, "🎵 Love this song!")
                s.react(b, "Let's dance! 💃")
                s.add({ tt -> for (p in listOf(a, b)) if (p.def.has("dance")) p.move(tt, "dance", quiet = true, loops = 2f) else p.hop(tt) }, { idleNow(a) && idleNow(b) })
            }
        }
        return s
    }

    private fun chatLine(a: Pal, b: Pal, night: Boolean): Pair<String, String> {
        val own = mapOf(
            "robot" to listOf("Beep boop 🤖" to "Boop beep?", "My battery's at 100% ⚡" to "Show-off"),
            "bot" to listOf("Want to see my new moves?" to "Maybe later 😅", "I can jump really high!" to "Prove it!"),
            "fox" to listOf("Yip! 🦊" to "Hello, fluffy!", "Have you seen my tail?" to "It's behind you 😄"),
            "mage" to listOf("Abracadabra ✨" to "Nothing happened…", "I could turn you into a frog 🐸" to "Please don't"),
            "knight" to listOf("For honour! 🛡️" to "Calm down, it's Tuesday", "Has anyone seen my sword? ⚔️" to "You left it at home"),
            "rogue" to listOf("Shh… I'm sneaking 🤫" to "I can see you", "I found a coin 🪙" to "Finders keepers?"),
            "barbarian" to listOf("RAAAH! 💪" to "Inside voice, please", "I could lift this whole phone" to "Please don't"),
            "skeleton" to listOf("I've got a bone to pick 💀" to "Ha. Ha.", "I'm feeling a bit hollow today" to "Have some milk 🥛"),
            "cubey" to listOf("Is my head too square?" to "It's perfect 🟪", "Antenna check 📡" to "Signal's great!"),
        )
        val common = listOf(
            "Hey! 👋" to "Oh hi!", "Nice day, isn't it? ☀️" to "Perfect for a walk", "Did you see that?" to "See what? 👀",
            "I'm hungry 🍕" to "Again?!", "Knock knock" to "Who's there? 🚪", "Psst… want a secret? 🤫" to "Ooh, tell me!",
            "Coffee? ☕" to "Always.", "Look! A bug 🐞" to "Where?!", "What's on the phone today?" to "Lots of notifications 😅",
            "Do you like this wallpaper?" to "It's lovely 🌄", "Wanna be friends?" to "Already are 🤝",
        )
        if (night && rnd.nextFloat() < 0.5f) return pick(listOf("So sleepy… 🌙" to "Zzz… huh?", "Shouldn't we be asleep?" to "Five more minutes 😴"))
        val mine = own[a.def.id]
        return if (mine != null && rnd.nextFloat() < 0.45f) pick(mine) else pick(common)
    }
    private fun followUp() = pick(listOf("Want to race later?" to "You're on! 🏁", "Same time tomorrow?" to "Deal 👍", "You're funny 😄" to "I know 😎",
        "Let's explore the home screen" to "After a nap", "Tell me a joke" to "Why did the phone wear glasses? To improve its apps 🤓"))
    private fun thought(p: Pal, music: Boolean, night: Boolean) = when {
        music -> pick(listOf("🎵", "♪ la la la", "Good song 🎧"))
        night -> pick(listOf("Zzz…", "🌙", "So sleepy…"))
        else -> pick(listOf("🤔", "Hmm…", "🍕?", "What's that?", "☁️", "Nice wallpaper", "So bored…", "✨"))
    }
}
