package com.trindev.voicemonitor.commands

/**
 * Single source of truth for when a region gesture may be injected
 * (ADR-0006). Checked at emit time by the ViewModel AND re-checked before
 * every dispatched MotionEvent by the host activity — a dialog can appear
 * during the ~800ms an injected gesture spans, and a synthetic touch must
 * never land while ANY dialog is up (confirm, cuff size, settings), during
 * the power-off blackout, or in mapping mode.
 *
 * Pure JVM (no android.*) so it is unit-testable headless.
 */
object InjectionGuard {
    fun allowed(dialogVisible: Boolean, blackout: Boolean, mappingMode: Boolean): Boolean =
        !dialogVisible && !blackout && !mappingMode
}
