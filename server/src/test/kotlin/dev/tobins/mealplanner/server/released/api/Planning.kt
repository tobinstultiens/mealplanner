// Frozen from v0.1.21 (76b6d43a87810f677f38e1a1e5a3c3c4b67a3c85) by scripts/freeze-api.sh. Do not edit: freeze again after a release.
package dev.tobins.mealplanner.released.api

import kotlinx.serialization.Serializable

/**
 * Why a recipe is suggested for the week's dinners. A recipe may be suggested on several grounds; the suggestions are
 * mixed from all of them, so that they are not offers only. Only `GET .../planning/suggestions` sent it, a route issue 479
 * removed with the planning screen. It stays while a release whose frozen types have it is supported: `ReleasedAppTest`
 * checks every frozen enum against this module's.
 */
enum class SuggestionGround {
    /** One of its ingredients is on offer at a store of the account during the week, and that makes it cheaper. */
    ON_OFFER,

    /** It uses something on hand, or the rest of a fresh pack a dinner already chosen opens. */
    USES_WHAT_IS_THERE,

    /** It is rated high, or it was last eaten weeks ago. */
    FAVOURITE,

    /**
     * It was never planned (or only ever skipped), in an earlier week or this one: one to try. Its own ground rather than
     * a favourite's, so that the app can say "Not tried yet".
     */
    NOT_TRIED_YET,
}
