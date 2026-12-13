package io.github.jonathandwise.consensus.domain

// Same keys as AI_FLAGS in worker/src/ai.js, plus the ones the Worker adds itself.
object Flags {
    val labels: Map<String, String> = linkedMapOf(
        "slow_start" to "Slow start",
        "sagging_middle" to "Sags in the middle",
        "weak_ending" to "Weak ending",
        "cliffhanger" to "Ends on a cliffhanger",
        "too_long" to "Overlong",
        "confusing" to "Confusing plot",
        "violence" to "Graphic violence",
        "gore" to "Gore",
        "sexual_content" to "Sexual content",
        "jump_scares" to "Jump scares",
        "bleak" to "Bleak",
        "animal_harm" to "Animal harm",
        "shaky_cam" to "Shaky camera",
        "subtitles" to "Subtitles (not in English)",
        "canceled" to "Canceled show",
        "split" to "Critics and audiences disagree",
    )

    fun label(key: String): String = labels[key] ?: key.replace('_', ' ')
}
