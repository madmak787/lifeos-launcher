package me.khanamir.lifeos.pals

/**
 * A character: its rendered clips (res/raw/pal_<id>_<clip>.webp, transparent animated WebP made from the
 * character's own 3D animations), where its feet are in the frame, how tall it stands, how fast its feet
 * move in the walk and run clips, which one-shot moves it has, and who made it.
 */
class PalDef(
    val id: String, val name: String,
    /** Frame size and the line its feet stand on, in clip pixels. */
    val w: Int, val h: Int, val base: Float,
    /** Standing height in clip pixels (feet to top of head) and how big it is next to the others. */
    val stand: Float, val size: Float,
    /** Clips: name → (frames at 12 fps, loops). */
    val clips: Map<String, Pair<Int, Boolean>>,
    /** Feet speed in the walk and run clips, in standing heights per second. */
    val walk: Float, val run: Float,
    /** One-shot moves it does by itself, when tapped, and to greet the others. */
    val moves: List<String>,
    val credit: String,
) {
    fun has(c: String) = clips.containsKey(c)
    fun loop(c: String) = clips[c]?.second ?: true
    /** Length of a clip in seconds. */
    fun length(c: String) = (clips[c]?.first ?: 12) / 12f
    /** Side-view clips face right and are mirrored to face left; the rest face the viewer. */
    fun side(c: String) = c == "walk" || c == "run"
}
