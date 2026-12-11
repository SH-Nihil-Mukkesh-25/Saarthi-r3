package ai.saarthi.maga

import ai.saarthi.BuildConfig

/**
 * Maga mode (Tier C) switch. This file exists only in the "maga" build type, so release code
 * cannot reference it. Every Tier C feature checks [enabled] before it acts.
 */
object MagaMode {
    val enabled: Boolean get() = BuildConfig.MAGA_MODE
}
