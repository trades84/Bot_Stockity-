package com.trades84.botstockity

/**
 * INTERNAL UI protection switch.
 *
 * true  = LOCKED: changes to INTERNAL panel/dialog/browser UI are protected by
 *         .github/workflows/internal-ui-lock-guard.yml.
 * false = UNLOCKED: only use for a specifically user-approved INTERNAL UI change.
 *
 * This switch documents the app-side lock state. The GitHub Actions guard is
 * the enforcement mechanism that blocks protected file changes in pull requests.
 * It does not alter rendering, layout, factors, weights, or signal decisions.
 */
internal object InternalUiLock {
    const val LOCKED: Boolean = true
}
