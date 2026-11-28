package com.notahtv.online.ui

import android.view.View

/**
 * Animação fluida estilo Netflix / Android TV ao mover o foco do controle remoto.
 */
object FocusAnimator {
    fun attach(vararg views: View, scale: Float = 1.06f) {
        views.forEach { v ->
            v.setOnFocusChangeListener { view, hasFocus ->
                val target = if (hasFocus) scale else 1.0f
                view.animate()
                    .scaleX(target)
                    .scaleY(target)
                    .setDuration(140)
                    .start()
                view.elevation = if (hasFocus) 18f else 4f
            }
        }
    }
}
