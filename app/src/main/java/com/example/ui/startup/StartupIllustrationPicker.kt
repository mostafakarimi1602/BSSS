package com.example.ui.startup

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import com.example.R
import kotlin.random.Random

@Immutable
data class StartupIllustration(
    val id: String,
    @param:DrawableRes val drawableRes: Int
)

object StartupIllustrationPicker {
    val defaultPool: List<StartupIllustration> = listOf(
        StartupIllustration(
            id = "blueprint",
            drawableRes = R.drawable.img_startup_blueprint
        ),
        StartupIllustration(
            id = "blocks",
            drawableRes = R.drawable.img_startup_blocks
        ),
        StartupIllustration(
            id = "launch",
            drawableRes = R.drawable.img_startup_launch
        ),
        StartupIllustration(
            id = "studio",
            drawableRes = R.drawable.img_startup_studio
        )
    )

    /**
     * Picks a random index in [0, poolSize) guaranteeing no immediate repetition
     * when [poolSize] > 1 and [previousIndex] is a valid index.
     */
    fun selectNextIndex(
        poolSize: Int,
        previousIndex: Int,
        random: Random = Random.Default
    ): Int {
        if (poolSize <= 0) return -1
        if (poolSize == 1) return 0
        val normalizedPrevious = if (previousIndex in 0 until poolSize) previousIndex else -1
        if (normalizedPrevious == -1) {
            return random.nextInt(poolSize)
        }
        val offset = random.nextInt(poolSize - 1)
        return if (offset >= normalizedPrevious) offset + 1 else offset
    }

    fun selectNext(
        previousIndex: Int,
        pool: List<StartupIllustration> = defaultPool,
        random: Random = Random.Default
    ): Pair<Int, StartupIllustration?> {
        val nextIndex = selectNextIndex(pool.size, previousIndex, random)
        val illustration = pool.getOrNull(nextIndex)
        return nextIndex to illustration
    }
}
