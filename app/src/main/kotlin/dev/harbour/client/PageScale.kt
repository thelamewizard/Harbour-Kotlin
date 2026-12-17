package dev.harbour.client

internal object PageScale {
    // Limit virtual dimensions on narrow split screens and high-density phones.
    fun factor(width: Int, height: Int, density: Float, fit: Boolean): Float {
        if (!fit || width <= 0 || height <= 0 || density <= 0f) return 1f
        return maxOf(width / (1024f * density), 1f / 3f, maxOf(width, height) / 7900f)
            .coerceAtMost(1f)
    }
}
