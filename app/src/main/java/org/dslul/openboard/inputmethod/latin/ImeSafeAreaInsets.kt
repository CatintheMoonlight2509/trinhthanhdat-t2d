package org.dslul.openboard.inputmethod.latin

import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat

/** Resolves the part of the IME window occupied by system-owned navigation UI. */
internal object ImeSafeAreaInsets {
    @JvmStatic
    fun resolve(windowInsets: WindowInsetsCompat): Insets = merge(
        windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars()),
        windowInsets.getInsets(WindowInsetsCompat.Type.captionBar()),
    )

    @JvmStatic
    fun merge(first: Insets, second: Insets): Insets = Insets.of(
        maxOf(first.left, second.left),
        maxOf(first.top, second.top),
        maxOf(first.right, second.right),
        maxOf(first.bottom, second.bottom),
    )
}
