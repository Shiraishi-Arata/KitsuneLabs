package com.arata.kitsunelabs.launcher.sponsor

enum class SponsorPlanEffect {
    LAPIS,
    RED_CAT_HAT,
    GOLDEN_TOKEN,
    EMERALD;

    companion object {
        private const val LAPIS_PREFIX = "c1e7e62e"
        private const val RED_CAT_HAT_PREFIX = "c3a32536"
        private const val GOLDEN_TOKEN_PREFIX = "c4b309b8"

        fun of(planId: String): SponsorPlanEffect = when {
            planId.startsWith(LAPIS_PREFIX, ignoreCase = true) -> LAPIS
            planId.startsWith(RED_CAT_HAT_PREFIX, ignoreCase = true) -> RED_CAT_HAT
            planId.startsWith(GOLDEN_TOKEN_PREFIX, ignoreCase = true) -> GOLDEN_TOKEN
            else -> EMERALD
        }
    }
}
