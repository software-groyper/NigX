package app.crimera.patches.newx.timeline.postfilter

import app.crimera.patches.newx.ads.newXHideAdsPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.morphe.patcher.patch.patch

@Suppress("unused")
val newXHideElonMuskPatch =
    patch(
        name = "NewX: Hide Elon Musk in For You",
        description = "Hides posts authored by Elon Musk in the For You home feed.",
        default = true,
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXTimelineTextModelAdapterPatch, newXHideAdsPatch)

        newXSettings {
            category(Categories.CONTENT) {
                toggle(
                    id = "newx.content.hide_elon_musk_for_you",
                    strings = settingStrings("piko_newx_hide_elon_musk_for_you_title"),
                    order = 400,
                    defaultValue = false,
                )
            }
        }
    }
