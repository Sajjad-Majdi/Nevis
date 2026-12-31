package com.sm.nevis

import android.annotation.TargetApi
import android.os.Build
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/** A sheet over the page: it comes up from below, and "back" closes it. */
abstract class Over(protected val a: MainActivity, private val stage: FrameLayout) {
    protected val view = Narrow(a).apply {
        isClickable = true
        Ink.skin(this) { setBackgroundColor(Ink.now[Ink.PAGE]) }
    }
    protected var open = true
        private set
    private var caller: Any? = null

    protected fun rise(inside: View) {
        view.addView(inside, FrameLayout.LayoutParams(FILL, FILL))
        stage.addView(view, FrameLayout.LayoutParams(FILL, FILL))
        view.alpha = 0f
        view.translationY = view.px(40f).toFloat()
        view.animate().alpha(1f).translationY(0f).setDuration(300).setInterpolator(DecelerateInterpolator(1.8f)).start()
        if (Build.VERSION.SDK_INT >= 33) back(true)
    }

    /** What "back" does. */
    abstract fun leave()

    protected fun sink(): Boolean {
        if (!open) return false
        open = false
        if (Build.VERSION.SDK_INT >= 33) back(false)
        view.isClickable = false
        view.animate().alpha(0f).translationY(view.px(40f).toFloat()).setDuration(200).withEndAction { Ink.forget(view); stage.removeView(view) }.start()
        return true
    }

    @TargetApi(33)
    private fun back(on: Boolean) {
        val d = a.onBackInvokedDispatcher
        if (on) OnBackInvokedCallback { leave() }.let { caller = it; d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        else (caller as? OnBackInvokedCallback)?.let(d::unregisterOnBackInvokedCallback)
    }
}
