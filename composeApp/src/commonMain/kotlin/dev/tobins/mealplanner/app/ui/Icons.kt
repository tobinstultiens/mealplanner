package dev.tobins.mealplanner.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The few icons the app uses, as our own vectors: an icon library would add thousands of
 * unused ones to the web build, which is already short on memory when compiling.
 *
 * The shapes are Google's Material Symbols (outlined style, weight 400, 24 px; the
 * "Filled" ones are the same symbol with fill 1), copied unchanged from
 * https://github.com/google/material-design-icons (`symbols/web/<name>/materialsymbolsoutlined`)
 * and licensed under the Apache License 2.0. Each is named after what it means in this app;
 * its KDoc gives the symbol's own name, for finding it again.
 *
 * Icons that point in the reading direction (back, the chevrons, the open book) mirror
 * themselves in right-to-left layouts.
 */
object AppIcons {
    /** Material Symbol `arrow_back`. */
    val Back: ImageVector by lazy {
        symbol(
            "Back",
            "m313-440 224 224-57 56-320-320 320-320 57 56-224 224h487v80H313Z",
            autoMirror = true,
        )
    }

    /** Material Symbol `chevron_left`. */
    val ChevronLeft: ImageVector by lazy {
        symbol(
            "ChevronLeft",
            "M560-240 320-480l240-240 56 56-184 184 184 184-56 56Z",
            autoMirror = true,
        )
    }

    /** Material Symbol `keyboard_arrow_down`: a card that opens; turned over, one that closes. */
    val ChevronDown: ImageVector by lazy { symbol("ChevronDown", "M480-344 240-584l56-56 184 184 184-184 56 56-240 240Z") }

    /** Material Symbol `more_vert`. */
    val More: ImageVector by lazy {
        symbol(
            "More",
            "M480-160q-33 0-56.5-23.5T400-240q0-33 23.5-56.5T480-320q33 0 56.5 23.5T560-240q0 33-23.5 56.5T480-160Zm0-240q-33 0-56.5-23.5T400-480q0-33 23.5-56.5T480-560q33 0 56.5 23.5T560-480q0 33-23.5 56.5T480-400Zm0-240q-33 0-56.5-23.5T400-720q0-33 23.5-56.5T480-800q33 0 56.5 23.5T560-720q0 33-23.5 56.5T480-640Z",
        )
    }

    /** Material Symbol `more_horiz`: the three dots of a meal's menu (issue 524). */
    val MoreHoriz: ImageVector by lazy {
        symbol(
            "MoreHoriz",
            "M240-400q-33 0-56.5-23.5T160-480q0-33 23.5-56.5T240-560q33 0 56.5 23.5T320-480q0 33-23.5 56.5T240-400Zm240 0q-33 0-56.5-23.5T400-480q0-33 23.5-56.5T480-560q33 0 56.5 23.5T560-480q0 33-23.5 56.5T480-400Zm240 0q-33 0-56.5-23.5T640-480q0-33 23.5-56.5T720-560q33 0 56.5 23.5T800-480q0 33-23.5 56.5T720-400Z",
        )
    }

    /** Material Symbol `close`. */
    val Close: ImageVector by lazy {
        symbol(
            "Close",
            "m256-200-56-56 224-224-224-224 56-56 224 224 224-224 56 56-224 224 224 224-56 56-224-224-224 224Z",
        )
    }

    /** Material Symbol `search`: the way into the comparison of the stores' products. */
    val Search: ImageVector by lazy {
        symbol(
            "Search",
            "M784-120 532-372q-30 24-69 38t-83 14q-109 0-184.5-75.5T120-580q0-109 75.5-184.5T380-840q109 0 184.5 75.5T640-580q0 44-14 83t-38 69l252 252-56 56ZM380-400q75 0 127.5-52.5T560-580q0-75-52.5-127.5T380-760q-75 0-127.5 52.5T200-580q0 75 52.5 127.5T380-400Z",
        )
    }

    /** A lightning bolt, the torch of the barcode scanner when it is on. */
    val Torch: ImageVector by lazy { symbol("Torch", "M560-880 240-480h200l-40 400 320-440H520Z") }

    /** The bolt struck through, the torch when it is off. */
    val TorchOff: ImageVector by lazy { symbol("TorchOff", "M560-880 240-480h200l-40 400 320-440H520Z M140-820 200-880 880-200 820-140Z") }

    /** Material Symbol `add`. */
    val Add: ImageVector by lazy {
        symbol(
            "Add",
            "M440-440H200v-80h240v-240h80v240h240v80H520v240h-80v-240Z",
        )
    }

    /** Material Symbol `backspace`: the key of the amount sheet that erases the last figure. */
    val Erase: ImageVector by lazy {
        symbol(
            "Erase",
            "M360-200q-20 0-37.5-9T294-234L120-480l174-246q11-16 28.5-25t37.5-9h400q33 0 56.5 23.5T840-680v400q0 33-23.5 56.5T760-200H360Zm400-80v-400 400Zm-400 0h400v-400H360L218-480l142 200Zm96-40 104-104 104 104 56-56-104-104 104-104-56-56-104 104-104-104-56 56 104 104-104 104 56 56Z",
            autoMirror = true,
        )
    }

    /** Material Symbol `check`. */
    val Check: ImageVector by lazy {
        symbol(
            "Check",
            "M382-240 154-468l57-57 171 171 367-367 57 57-424 424Z",
        )
    }

    /** Material Symbol `barcode`. */
    val Barcode: ImageVector by lazy {
        symbol(
            "Barcode",
            "M40-200v-560h80v560H40Zm120 0v-560h80v560h-80Zm120 0v-560h40v560h-40Zm120 0v-560h80v560h-80Zm120 0v-560h120v560H520Zm160 0v-560h40v560h-40Zm120 0v-560h120v560H800Z",
        )
    }

    /** Material Symbol `photo_camera`. */
    val Camera: ImageVector by lazy {
        symbol(
            "Camera",
            "M480-260q75 0 127.5-52.5T660-440q0-75-52.5-127.5T480-620q-75 0-127.5 52.5T300-440q0 75 52.5 127.5T480-260Zm0-80q-42 0-71-29t-29-71q0-42 29-71t71-29q42 0 71 29t29 71q0 42-29 71t-71 29ZM160-120q-33 0-56.5-23.5T80-200v-480q0-33 23.5-56.5T160-760h126l74-80h240l74 80h126q33 0 56.5 23.5T880-680v480q0 33-23.5 56.5T800-120H160Zm0-80h640v-480H638l-73-80H395l-73 80H160v480Zm320-240Z",
        )
    }

    /** Material Symbol `sync`. */
    val Sync: ImageVector by lazy {
        symbol(
            "Sync",
            "M160-160v-80h110l-16-14q-52-46-73-105t-21-119q0-111 66.5-197.5T400-790v84q-72 26-116 88.5T240-478q0 45 17 87.5t53 78.5l10 10v-98h80v240H160Zm400-10v-84q72-26 116-88.5T720-482q0-45-17-87.5T650-648l-10-10v98h-80v-240h240v80H690l16 14q49 49 71.5 106.5T800-482q0 111-66.5 197.5T560-170Z",
        )
    }

    /** Material Symbol `edit`. */
    val Edit: ImageVector by lazy {
        symbol(
            "Edit",
            "M200-200h57l391-391-57-57-391 391v57Zm-80 80v-170l528-527q12-11 26.5-17t30.5-6q16 0 31 6t26 18l55 56q12 11 17.5 26t5.5 30q0 16-5.5 30.5T817-647L290-120H120Zm640-584-56-56 56 56Zm-141 85-28-29 57 57-29-28Z",
        )
    }

    /** Material Symbol `person`. */
    val Person: ImageVector by lazy {
        symbol(
            "Person",
            "M480-480q-66 0-113-47t-47-113q0-66 47-113t113-47q66 0 113 47t47 113q0 66-47 113t-113 47ZM160-160v-112q0-34 17.5-62.5T224-378q62-31 126-46.5T480-440q66 0 130 15.5T736-378q29 15 46.5 43.5T800-272v112H160Zm80-80h480v-32q0-11-5.5-20T700-306q-54-27-109-40.5T480-360q-56 0-111 13.5T260-306q-9 5-14.5 14t-5.5 20v32Zm240-320q33 0 56.5-23.5T560-640q0-33-23.5-56.5T480-720q-33 0-56.5 23.5T400-640q0 33 23.5 56.5T480-560Zm0-80Zm0 400Z",
        )
    }

    /** Material Symbol `settings`. */
    val Settings: ImageVector by lazy {
        symbol(
            "Settings",
            "m370-80-16-128q-13-5-24.5-12T307-235l-119 50L78-375l103-78q-1-7-1-13.5v-27q0-6.5 1-13.5L78-585l110-190 119 50q11-8 23-15t24-12l16-128h220l16 128q13 5 24.5 12t22.5 15l119-50 110 190-103 78q1 7 1 13.5v27q0 6.5-2 13.5l103 78-110 190-118-50q-11 8-23 15t-24 12L590-80H370Zm70-80h79l14-106q31-8 57.5-23.5T639-327l99 41 39-68-86-65q5-14 7-29.5t2-31.5q0-16-2-31.5t-7-29.5l86-65-39-68-99 42q-22-23-48.5-38.5T533-694l-13-106h-79l-14 106q-31 8-57.5 23.5T321-633l-99-41-39 68 86 64q-5 15-7 30t-2 32q0 16 2 31t7 30l-86 65 39 68 99-42q22 23 48.5 38.5T427-266l13 106Zm42-180q58 0 99-41t41-99q0-58-41-99t-99-41q-59 0-99.5 41T342-480q0 58 40.5 99t99.5 41Zm-2-140Z",
        )
    }

    /** Material Symbol `format_list_bulleted`: the diary's list of entries. */
    val Diary: ImageVector by lazy {
        symbol(
            "Diary",
            "M360-200v-80h480v80H360Zm0-240v-80h480v80H360Zm0-240v-80h480v80H360ZM200-160q-33 0-56.5-23.5T120-240q0-33 23.5-56.5T200-320q33 0 56.5 23.5T280-240q0 33-23.5 56.5T200-160Zm0-240q-33 0-56.5-23.5T120-480q0-33 23.5-56.5T200-560q33 0 56.5 23.5T280-480q0 33-23.5 56.5T200-400Zm0-240q-33 0-56.5-23.5T120-720q0-33 23.5-56.5T200-800q33 0 56.5 23.5T280-720q0 33-23.5 56.5T200-640Z",
        )
    }

    /** Material Symbol `shopping_cart`. */
    val Shopping: ImageVector by lazy {
        symbol(
            "Shopping",
            "M280-80q-33 0-56.5-23.5T200-160q0-33 23.5-56.5T280-240q33 0 56.5 23.5T360-160q0 33-23.5 56.5T280-80Zm400 0q-33 0-56.5-23.5T600-160q0-33 23.5-56.5T680-240q33 0 56.5 23.5T760-160q0 33-23.5 56.5T680-80ZM246-720l96 200h280l110-200H246Zm-38-80h590q23 0 35 20.5t1 41.5L692-482q-11 20-29.5 31T622-440H324l-44 80h480v80H280q-45 0-68-39.5t-2-78.5l54-98-144-304H40v-80h130l38 80Zm134 280h280-280Z",
        )
    }

    /** Material Symbol `shopping_cart (filled)`. */
    val ShoppingFilled: ImageVector by lazy {
        symbol(
            "ShoppingFilled",
            "M280-80q-33 0-56.5-23.5T200-160q0-33 23.5-56.5T280-240q33 0 56.5 23.5T360-160q0 33-23.5 56.5T280-80Zm400 0q-33 0-56.5-23.5T600-160q0-33 23.5-56.5T680-240q33 0 56.5 23.5T760-160q0 33-23.5 56.5T680-80ZM208-800h590q23 0 35 20.5t1 41.5L692-482q-11 20-29.5 31T622-440H324l-44 80h480v80H280q-45 0-68-39.5t-2-78.5l54-98-144-304H40v-80h130l38 80Z",
        )
    }

    /** Material Symbol `menu_book`. */
    val Recipes: ImageVector by lazy {
        symbol(
            "Recipes",
            "M560-564v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-600q-38 0-73 9.5T560-564Zm0 220v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-380q-38 0-73 9t-67 27Zm0-110v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-490q-38 0-73 9.5T560-454ZM260-320q47 0 91.5 10.5T440-278v-394q-41-24-87-36t-93-12q-36 0-71.5 7T120-692v396q35-12 69.5-18t70.5-6Zm260 42q44-21 88.5-31.5T700-320q36 0 70.5 6t69.5 18v-396q-33-14-68.5-21t-71.5-7q-47 0-93 12t-87 36v394Zm-40 118q-48-38-104-59t-116-21q-42 0-82.5 11T100-198q-21 11-40.5-1T40-234v-482q0-11 5.5-21T62-752q46-24 96-36t102-12q58 0 113.5 15T480-740q51-30 106.5-45T700-800q52 0 102 12t96 36q11 5 16.5 15t5.5 21v482q0 23-19.5 35t-40.5 1q-37-20-77.5-31T700-240q-60 0-116 21t-104 59ZM280-494Z",
            autoMirror = true,
        )
    }

    /** Material Symbol `menu_book (filled)`. */
    val RecipesFilled: ImageVector by lazy {
        symbol(
            "RecipesFilled",
            "M560-564v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-600q-38 0-73 9.5T560-564Zm0 220v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-380q-38 0-73 9t-67 27Zm0-110v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-490q-38 0-73 9.5T560-454Zm-40 176q44-21 88.5-31.5T700-320q36 0 70.5 6t69.5 18v-396q-33-14-68.5-21t-71.5-7q-47 0-93 12t-87 36v394Zm-40 118q-48-38-104-59t-116-21q-42 0-82.5 11T100-198q-21 11-40.5-1T40-234v-482q0-11 5.5-21T62-752q47-23 96.5-35.5T260-800q58 0 113.5 15T480-740q51-30 106.5-45T700-800q52 0 101.5 12.5T898-752q11 5 16.5 15t5.5 21v482q0 23-19.5 35t-40.5 1q-37-20-77.5-31T700-240q-60 0-116 21t-104 59Z",
            autoMirror = true,
        )
    }

    /** Material Symbol `leaderboard`. */
    val Progress: ImageVector by lazy {
        symbol(
            "Progress",
            "M160-200h160v-320H160v320Zm240 0h160v-560H400v560Zm240 0h160v-240H640v240ZM80-120v-480h240v-240h320v320h240v400H80Z",
        )
    }

    /** Material Symbol `leaderboard (filled)`. */
    val ProgressFilled: ImageVector by lazy {
        symbol(
            "ProgressFilled",
            "M80-120v-480h220v480H80Zm290 0v-720h220v720H370Zm290 0v-400h220v400H660Z",
        )
    }

    /** Material Symbol `star`. */
    val Star: ImageVector by lazy {
        symbol(
            "Star",
            "m354-287 126-76 126 77-33-144 111-96-146-13-58-136-58 135-146 13 111 97-33 143ZM233-120l65-281L80-590l288-25 112-265 112 265 288 25-218 189 65 281-247-149-247 149Zm247-350Z",
        )
    }

    /** Material Symbol `star (filled)`. */
    val StarFilled: ImageVector by lazy {
        symbol(
            "StarFilled",
            "m233-120 65-281L80-590l288-25 112-265 112 265 288 25-218 189 65 281-247-149-247 149Z",
        )
    }

    /** Material Symbol `warning`. */
    val Warning: ImageVector by lazy {
        symbol(
            "Warning",
            "m40-120 440-760 440 760H40Zm138-80h604L480-720 178-200Zm302-40q17 0 28.5-11.5T520-280q0-17-11.5-28.5T480-320q-17 0-28.5 11.5T440-280q0 17 11.5 28.5T480-240Zm-40-120h80v-200h-80v200Zm40-100Z",
        )
    }

    /** Material Symbol `error`. */
    val Error: ImageVector by lazy {
        symbol(
            "Error",
            "M480-280q17 0 28.5-11.5T520-320q0-17-11.5-28.5T480-360q-17 0-28.5 11.5T440-320q0 17 11.5 28.5T480-280Zm-40-160h80v-240h-80v240Zm40 360q-83 0-156-31.5T197-197q-54-54-85.5-127T80-480q0-83 31.5-156T197-763q54-54 127-85.5T480-880q83 0 156 31.5T763-763q54 54 85.5 127T880-480q0 83-31.5 156T763-197q-54 54-127 85.5T480-80Zm0-80q134 0 227-93t93-227q0-134-93-227t-227-93q-134 0-227 93t-93 227q0 134 93 227t227 93Zm0-320Z",
        )
    }

    /** Every icon, for checking that all of them can be built. */
    internal val all: List<ImageVector> by lazy {
        listOf(
            Back, ChevronLeft, ChevronDown, More, Close, Torch, TorchOff, Add, Sync, Edit, Person, Settings, Diary, Shopping,
            ShoppingFilled, Recipes, RecipesFilled, Progress, ProgressFilled, Star, StarFilled, Warning, Error, Search,
        )
    }
}

/**
 * Builds a 24 dp icon from the path of a Material Symbol's SVG. Those are drawn in a square of
 * [viewport] units whose top is at y = -[viewport] (`viewBox="0 -960 960 960"`), hence the shift
 * down; the few older ones drawn in a plain 24 × 24 square pass `viewport = 24f` and are not shifted.
 */
private fun symbol(name: String, path: String, viewport: Float = 960f, autoMirror: Boolean = false): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = viewport,
        viewportHeight = viewport,
        autoMirror = autoMirror,
    )
        .addGroup(translationY = if (viewport == 24f) 0f else viewport)
        .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black))
        .clearGroup()
        .build()
