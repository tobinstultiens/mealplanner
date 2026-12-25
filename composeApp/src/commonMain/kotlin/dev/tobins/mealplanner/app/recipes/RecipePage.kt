package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.DeletedRecipe
import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipeOffer
import dev.tobins.mealplanner.api.RecipeServing
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.KeepScreenOn
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNotice
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberScreenMemory
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ConfirmDialog
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.MarkdownText
import dev.tobins.mealplanner.app.ui.SectionHeader
import dev.tobins.mealplanner.app.ui.SubScreen
import dev.tobins.mealplanner.app.ui.UndoBar
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.rememberChangeQueue
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.app.ui.todayIso
import kotlinx.coroutines.launch

/**
 * A recipe as its page (issue 472, `docs/design/redesign/Recipe.dc.html`; issue 535, `docs/design/recipes-ux/Recipe.dc.html`):
 * the photo, what this week's offers save, a serving's kcal and macros, what eating it today leaves of the day, the rating,
 * the ingredients for a number of servings with the offer on each, the steps with the way into cook mode, and the buttons
 * "Log it now" and "Pick for this week". An offer can be said not to be its ingredient, and a line the app could not count
 * says so.
 *
 * One of my recipes has "Edit" ([onEdit]) and a menu in its header: "Duplicate" opens the copy ([onOpen]) with the bar of
 * [undo] there, "Cook", "Not a meal", and "Delete", after which [onDeleted] goes to "My recipes", where the bar offers
 * "Undo". A recipe of the bank has "Add to my recipes" in their place, with the bar here, and no rating or buttons below
 * until it is added.
 * [initiallyCooking] only says where a new screen starts (pictures and tests start it in cook mode).
 *
 * NEVO's values are credited to [nutritionSource] at the foot of the page, as NEVO's terms ask (`docs/data-sources.md`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipePageScreen(
    api: ApiClient,
    recipeId: Long,
    nutritionSource: String?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpen: (Long) -> Unit,
    onDeleted: (DeletedRecipe) -> Unit,
    undo: RecipeUndo = rememberRecipeUndo(),
    initiallyCooking: Boolean = false,
) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val frontReturns = rememberFrontReturns()
    val snackbar = remember { SnackbarHostState() }
    val memory = rememberScreenMemory()
    val server = remember(api) { api.recipePageServer() }
    val latestStrings by rememberUpdatedState(t)
    val changes = rememberChangeQueue("recipe:$recipeId")
    val state = remember(server, changes, memory, recipeId) {
        RecipePageState(server, scope, changes, memory, recipeId, { latestStrings }, PageVoice(snackbar), mondayOf(todayIso()), todayIso())
    }
    var cooking by rememberSaveable(recipeId) { mutableStateOf(initiallyCooking) }
    var progress by rememberSaveable(recipeId, stateSaver = CookProgress.Saver) { mutableStateOf(CookProgress()) }
    var menuOpen by rememberSaveable(recipeId) { mutableStateOf(false) }
    var photoMenuOpen by rememberSaveable(recipeId) { mutableStateOf(false) }
    var removingPhoto by rememberSaveable(recipeId) { mutableStateOf(false) }
    val picker = rememberRecipePhotoPicker(
        onPicked = state::setPhoto,
        onProblem = { problem -> scope.launch { snackbar.showSnackbar(latestStrings(problem.message())) } },
    )
    BackHandler(enabled = cooking) { cooking = false }
    KeepScreenOn(cooking)

    LaunchedEffect(state, frontReturns) { state.refresh() }
    val current = state.page
    val detail = (current as? Load.Ready)?.value?.detail
    val summary = detail?.summary

    if (cooking && current is Load.Ready) {
        SubScreen(summary?.title.orEmpty(), { cooking = false }, snackbar = snackbar) { padding ->
            val makes = summary?.servings?.takeIf { it > 0 }
            CookMode(current.value.detail, makes?.let { state.servings.toDouble() / it }, progress, { progress = it }, modifier = Modifier.padding(padding))
        }
        return
    }

    // The bar of "Duplicate" belongs to the copy's page, which it opened; that of "Add to my recipes" to the page added from.
    val offered = undo.offered
    val bar: Pair<String, () -> Unit>? = when {
        offered is RecipeUndoOffer.Copied && offered.copyId == recipeId ->
            t(RecipesMsg.COPY_MADE) to { if (undo.take(offered)) state.undoCopy(offered, onOpen) }
        offered is RecipeUndoOffer.Added && offered.recipeId == recipeId ->
            addedText(t, t(RecipesMsg.ADDED_ONE, offered.title), offered.unlinked) to { if (undo.take(offered)) state.undoAdd() }
        else -> null
    }
    Scaffold(
        snackbarHost = { AppSnackbarHost(snackbar) },
        bottomBar = {
            // The footer clears the system bar itself; without it (a recipe of the bank) the line under the page does.
            val footer = current is Load.Ready && state.mine && state.hasServings
            Column {
                RefreshNotice(state.loaded, aboveSystemBar = !footer) { scope.launch { state.refresh() } }
                if (footer) Footer(state)
            }
        },
        floatingActionButton = {
            bar?.let { (message, onUndo) -> UndoBar(message, onUndo, Modifier.padding(horizontal = 16.dp)) }
        },
        floatingActionButtonPosition = FabPosition.Center,
    ) { padding ->
        // What stands above the recipe: the header, with the name in at most [titleLines] lines.
        val top: @Composable (titleLines: Int) -> Unit = { titleLines ->
            Header(summary?.title.orEmpty(), titleLines, onBack) {
                when {
                    summary == null -> Unit
                    summary.added -> {
                        EditButton(t(RecipesMsg.EDIT), onEdit)
                        BarAction(AppIcons.More, t(RecipesMsg.MORE_FOR_RECIPE), onClick = { menuOpen = true })
                    }
                    else -> Unit
                }
            }
            // The one thing a recipe of the bank asks for stands under the title, where its wording fits on one line.
            if (summary != null && !summary.added) AddToMineButton(t(RecipesMsg.ADD_TO_MY_RECIPES), enabled = !state.acting) { state.add(undo::offer) }
        }
        Column(Modifier.padding(padding).fillMaxSize()) {
            when (current) {
                Load.Loading -> {
                    top(PINNED_TITLE_LINES)
                    LoadingState()
                }
                is Load.Failed -> {
                    top(PINNED_TITLE_LINES)
                    ErrorMessage(t(RecipesMsg.RECIPE_LOAD_FAILED), current) { scope.launch { state.refresh() } }
                }
                is Load.Ready -> ScrollingPage(top) {
                    // A photo is taken or chosen on the phone; where it cannot be ([picker] null, the browser), the page shows the picture alone.
                    val onPhoto = { photoMenuOpen = true }.takeIf { picker != null && state.mine }
                    Body(state, current.value, nutritionSource, onPhoto) { cooking = true }
                }
            }
        }
    }

    if (menuOpen && summary != null && summary.added) {
        RecipeMenuSheet(
            summary.title,
            isMeal = state.isMeal,
            canCook = detail.canCook(),
            actions = RecipeMenuActions(
                onDuplicate = { state.duplicate { copy -> undo.offer(RecipeUndoOffer.Copied(copy.summary.id, recipeId)); onOpen(copy.summary.id) } },
                onCook = { cooking = true },
                onMeal = state::setMeal,
                onDelete = { state.delete(onDeleted) },
            ),
            onDismiss = { menuOpen = false },
        )
    }
    if (photoMenuOpen && picker != null && summary != null) {
        PhotoMenuSheet(
            summary.title,
            canPhotograph = picker.canPhotograph,
            canRemove = state.hasPicture,
            actions = PhotoMenuActions(onTake = picker::photograph, onChoose = picker::choose, onRemove = { removingPhoto = true }),
            onDismiss = { photoMenuOpen = false },
        )
    }
    if (removingPhoto) {
        ConfirmDialog(
            t(RecipesMsg.PHOTO_REMOVE_TITLE), t(RecipesMsg.PHOTO_REMOVE_TEXT), t(RecipesMsg.PHOTO_KEEP), t(RecipesMsg.PHOTO_REMOVE_ACTION),
            onKeep = { removingPhoto = false },
            onAction = { removingPhoto = false; state.removePhoto() },
        )
    }
}

/** What the app says when no photo came from the camera or the phone's pictures. */
internal fun PhotoProblem.message(): RecipesMsg = when (this) {
    PhotoProblem.CAMERA_REFUSED -> RecipesMsg.PHOTO_CAMERA_REFUSED
    PhotoProblem.CAMERA_UNAVAILABLE -> RecipesMsg.PHOTO_CAMERA_UNAVAILABLE
    PhotoProblem.UNREADABLE -> RecipesMsg.PHOTO_UNREADABLE
}

/** Whether the recipe has something cook mode can show: ingredients or steps. */
private fun RecipeDetail.canCook(): Boolean = ingredients.isNotEmpty() || instructions.isNotBlank()

/** The page's [PicksVoice] as snackbars. */
private class PageVoice(private val snackbar: SnackbarHostState) : PicksVoice {
    override suspend fun say(sentence: String) {
        snackbar.showSnackbar(sentence)
    }
}

/**
 * The page scrolling as one, [top] included, so that a long name at a large font takes no room from the rest (issue 828).
 * Once [top] has scrolled up as far as its own height with the name cut to [PINNED_TITLE_LINES] lines, that shorter one
 * stays at the upper edge, so Back, "Edit" and the menu stay at hand. A name no longer than that looks as if its header
 * never moved, and every length goes by the same rule. Only one of the two is ever read out, so nothing is there twice.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScrollingPage(top: @Composable (titleLines: Int) -> Unit, body: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    var topHeight by remember { mutableIntStateOf(0) }
    var pinnedHeight by remember { mutableIntStateOf(0) }
    val scrolled by remember { derivedStateOf { scroll.value > 0 } }
    val pinned by remember { derivedStateOf { pinnedHeight > 0 && scroll.value > maxOf(0, topHeight - pinnedHeight) } }
    // What gets the focus is scrolled to below the header that stays, not behind it.
    val below = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (offset < pinnedHeight) offset - pinnedHeight else super.calculateScrollDistance(offset, size, containerSize)
        }
    }
    Box {
        CompositionLocalProvider(LocalBringIntoViewSpec provides below) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Column(Modifier.onSizeChanged { topHeight = it.height }.unreadWhen(pinned)) { top(Int.MAX_VALUE) }
                body()
            }
        }
        // Composed only once the page has moved; placed, so drawn and pressed, only once the header above has passed.
        if (scrolled) {
            // A surface, so that nothing shows through it and no press reaches what is under it.
            Surface(
                Modifier.onSizeChanged { pinnedHeight = it.height }
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { if (pinned) placeable.place(0, 0) }
                    }
                    .unreadWhen(!pinned),
                color = MaterialTheme.colorScheme.background,
            ) {
                Column { top(PINNED_TITLE_LINES) }
            }
        }
    }
}

/** Leaves what it modifies out for screen readers while [hidden]. */
private fun Modifier.unreadWhen(hidden: Boolean): Modifier = if (hidden) clearAndSetSemantics {} else this

/** How many lines of the name the header keeps while the page is scrolled down. */
private const val PINNED_TITLE_LINES = 2

/** The bare back arrow, the recipe's title in at most [titleLines] lines, and what the recipe has at the end ([actions]). */
@Composable
private fun Header(title: String, titleLines: Int, onBack: () -> Unit, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        BarAction(AppIcons.Back, LocalStrings.current(CommonMsg.BACK), onBack)
        // 20 sp, as `docs/design/recipes-ux/Recipe.dc.html` draws it beside "Edit" and the menu; a long word is broken after
        // its hyphen or hyphenated rather than cut anywhere where "Bewerken" leaves the title little room.
        Text(
            title,
            Modifier.weight(1f).padding(horizontal = 6.dp),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-0.02).em, lineBreak = LineBreak.Heading, hyphens = Hyphens.Auto,
            ),
            maxLines = titleLines,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

/** "Edit" at the end of the header, on the quiet fill, as the design draws it. */
@Composable
private fun EditButton(label: String, onClick: () -> Unit) {
    val colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.appColors.quietFill, contentColor = MaterialTheme.colorScheme.onSurface)
    // At most a third of a narrow phone, so that the title keeps room for its words.
    Button(
        onClick, Modifier.heightIn(min = 44.dp).widthIn(max = 132.dp), shape = ButtonShape, colors = colors,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) { ButtonLabel(label) }
}

/**
 * "Add to my recipes" in the primary colour, as wide as the page's cards under the header: the Dutch wording does not fit
 * beside the title.
 */
@Composable
private fun AddToMineButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).heightIn(min = 44.dp),
        enabled = enabled, shape = ButtonShape, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) { ButtonLabel(label) }
}

@Composable
private fun ButtonLabel(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 17.sp),
        textAlign = TextAlign.Center,
    )
}

private val ButtonShape = RoundedCornerShape(14.dp)

/**
 * What is below the header: the photo, the numbers, what today leaves, the rating, the ingredients and the steps. With
 * [onPhoto] (one of my recipes, on a phone) the photo opens the choices of a photo, and a recipe without one has the place
 * of it saying "Add a photo".
 */
@Composable
private fun Body(state: RecipePageState, data: RecipePageData, nutritionSource: String?, onPhoto: (() -> Unit)?, onCook: () -> Unit) {
    val t = LocalStrings.current
    val serving = state.oneServing
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PhotoPlace(recipePicture(data.detail.summary.imageUrl), state.sendingPhoto, onPhoto)
        if (state.hasServings && serving != null) {
            SavingAndCost(serving, data.detail.summary.minutes)
            OneServingCard(serving)
            state.leftToday?.let { TodayCard(it) }
        } else if (!state.hasServings) {
            // Nothing to count a serving of until the recipe says how many it makes; the editor is in the menu.
            Text(t(RecipesMsg.EDITOR_NO_SERVINGS), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // The rating is about one of my recipes: none until it is added.
        if (state.mine) RatingCard(state.stars, state::rate)
        IngredientsCard(state)
        if (data.detail.instructions.isNotBlank()) StepsCard(data.detail.instructions, onCook)
        if (data.detail.summary.nutrition != null) {
            nutritionSource?.let { Text(t(RecipesMsg.SOURCE, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/**
 * "Your rating" (or "Rate it") and five stars, filled in the primary colour up to the rating; the current rating again clears
 * it. Where the words and the stars do not fit on one line (a narrow phone, a large font) the stars go under the words.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RatingCard(rating: Int?, onRate: (Int?) -> Unit) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                t(if (rating != null) RecipesMsg.YOUR_RATING else RecipesMsg.RATE_IT),
                Modifier.padding(end = 8.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                for (star in 1..5) {
                    val filled = rating != null && star <= rating
                    Box(
                        Modifier.size(44.dp).clickable(role = Role.Button) { onRate(if (rating == star) null else star) }
                            .semantics { contentDescription = t.plural(RecipesPlural.RATE_STARS, star) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.StarFilled, contentDescription = null, Modifier.size(22.dp), tint = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.appColors.line)
                    }
                }
            }
        }
    }
}

/**
 * "Steps" with the way into cook mode ([onCook]) beside it, or under it where both do not fit on one line, and the recipe's
 * [instructions] under them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepsCard(instructions: String, onCook: () -> Unit) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    t(RecipesMsg.COOK_STEPS),
                    Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    t(RecipesMsg.COOK_ONE_STEP),
                    Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onCook).padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.appColors.greenText,
                )
            }
            // The steps can be selected and copied.
            SelectionContainer { MarkdownText(instructions) }
        }
    }
}

/**
 * The recipe's picture, 16:9 as wide as the page. With [onPhoto] it is pressed to change it, and without a picture the place
 * of one says "Add a photo" (`docs/design/recipes-ux/New.dc.html`); while a photo is [sending] a spinner stands over it.
 * Without [onPhoto], exactly the page there was before: the picture, or nothing.
 */
@Composable
private fun PhotoPlace(picture: RecipePicture?, sending: Boolean, onPhoto: (() -> Unit)?) {
    if (onPhoto == null) {
        picture?.let { RecipePhoto(it, Modifier.fillMaxWidth().aspectRatio(16f / 9f), corner = 16.dp) }
        return
    }
    val t = LocalStrings.current
    val shape = RoundedCornerShape(16.dp)
    val label = t(if (picture == null) RecipesMsg.ADD_A_PHOTO else RecipesMsg.CHANGE_PHOTO)
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(MaterialTheme.appColors.picture)
            .clickable(enabled = !sending, onClickLabel = label, role = Role.Button, onClick = onPhoto)
            .semantics { contentDescription = if (sending) t(RecipesMsg.PHOTO_SENDING) else label },
        contentAlignment = Alignment.Center,
    ) {
        when {
            picture != null -> RecipePhoto(picture, Modifier.fillMaxSize(), corner = 16.dp)
            !sending -> Text(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (sending) CircularProgressIndicator()
    }
}

/**
 * What the week's offers save on a serving and where, and what a serving costs with them and how long the recipe takes
 * ([minutes]), as `docs/design/recipes-ux/Recipe.dc.html` has it: "€2.10 per serving · 45 min".
 */
@Composable
private fun SavingAndCost(serving: RecipeServing, minutes: Int?) {
    val t = LocalStrings.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // At most half the line, as the saving's tag beside it has the rest: on a narrow phone at a large font both break onto a second line.
        val half = maxWidth / 2
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                serving.biggestSaving()?.let { (saving, store) -> SavingTag(t(RecipesMsg.SAVE_AT_THIS_WEEK, formatEuro(saving, t.locale), store.shortName())) }
            }
            val facts = listOfNotNull(serving.costPerServing?.let { t(RecipesMsg.COST_EACH, formatEuro(it, t.locale)) }, minutes?.let { timeText(t, it) })
            if (facts.isNotEmpty()) {
                Text(
                    facts.joinToString(" · "), Modifier.widthIn(max = half),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** One serving: its kcal big, and protein, fibre, carbs and fat each under a bar in its own colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OneServingCard(serving: RecipeServing) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t(RecipesMsg.ONE_SERVING), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                Text(serving.kcal.kcalText(), style = MaterialTheme.typography.headlineMedium.copy(fontSize = 40.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.025).em).numeric())
                Text("kcal", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Four across; from a font scale of 1.15 two rows of two, as "koolhydraten" no longer fits a quarter of the width.
            val perRow = if (LocalDensity.current.fontScale > 1.15f) 2 else 4
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                maxItemsInEachRow = perRow,
            ) {
                Macro(Modifier.weight(1f), serving.proteinG.gramsText(), t(RecipesMsg.UNIT_PROTEIN), colors.protein)
                Macro(Modifier.weight(1f), serving.fibreG.gramsText(), t(RecipesMsg.UNIT_FIBRE), colors.fibre)
                Macro(Modifier.weight(1f), serving.carbsG.gramsText(), t(RecipesMsg.UNIT_CARBS), colors.carbs)
                Macro(Modifier.weight(1f), serving.fatG.gramsText(), t(RecipesMsg.UNIT_FAT), colors.fat)
            }
        }
    }
}

/** One macro of a serving under a 3 dp bar of its colour. */
@Composable
private fun Macro(modifier: Modifier, value: String, label: String, bar: Color) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(bar))
        Text(value, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold).numeric())
        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What eating a serving today leaves of the day's kcal, and what protein and fibre it would reach. */
@Composable
private fun TodayCard(left: LeftToday) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t(RecipesMsg.IF_EAT_TODAY), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            val kcal = if (left.kcalLeft >= 0) t(RecipesMsg.KCAL_LEFT, left.kcalLeft) else t(RecipesMsg.KCAL_OVER, -left.kcalLeft)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(kcal) }
                    append(" " + t(RecipesMsg.AFTER_THIS_DINNER))
                },
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
            )
            Text(
                if (left.fibre != null && left.fibreTarget != null) {
                    t(RecipesMsg.LEFT_PROTEIN_FIBRE, left.protein, left.proteinTarget, left.fibre, left.fibreTarget)
                } else {
                    t(RecipesMsg.LEFT_PROTEIN, left.protein, left.proteinTarget)
                },
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "Ingredients for N" with its stepper, and a row for each ingredient. */
@Composable
private fun IngredientsCard(state: RecipePageState) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(t(RecipesMsg.INGREDIENTS_FOR, state.servings), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.hasServings) Stepper(state.servings, state::fewer, state::more)
            }
            var group: String? = null
            state.lines.forEach { line ->
                val heading = line.mapped.line.group
                if (heading != group) {
                    group = heading
                    heading?.let { SectionHeader(it, Modifier.padding(top = 8.dp)) }
                }
                HorizontalDivider(color = colors.rowDivider)
                IngredientRow(line) { offer -> state.notThisIngredient(line, offer) }
            }
        }
    }
}

/**
 * One ingredient: its name and the offer on it on the left, its amount on the right. Under them is the way to say the offer
 * is not this ingredient, or that the app could not count the line.
 */
@Composable
private fun IngredientRow(line: PageLine, onNotThis: (RecipeOffer) -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    Column(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(vertical = 4.dp), verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(line.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
                line.offer?.let { Text(it.dealAt(t), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = colors.offer) }
            }
            line.amount?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false) }
        }
        line.offer?.let { offer ->
            TextButton(onClick = { onNotThis(offer) }, Modifier.heightIn(min = 44.dp)) { Text(t(CommonMsg.NOT_THIS_INGREDIENT), style = MaterialTheme.typography.bodySmall) }
        }
        line.notCounted?.let { Text(t(it), style = MaterialTheme.typography.bodySmall, color = colors.checkText) }
    }
}

/** The number of servings with a button on each side, on the quiet fill. */
@Composable
private fun Stepper(servings: Int, onFewer: () -> Unit, onMore: () -> Unit) {
    val t = LocalStrings.current
    Row(Modifier.height(44.dp).background(MaterialTheme.appColors.quietFill, MaterialTheme.shapes.small), verticalAlignment = Alignment.CenterVertically) {
        StepperButton("−", t(RecipesMsg.ONE_SERVING_FEWER), onFewer)
        Text(servings.toString(), Modifier.widthIn(min = 20.dp), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold).numeric(), textAlign = TextAlign.Center)
        StepperButton("+", t(RecipesMsg.ONE_SERVING_MORE), onMore)
    }
}

@Composable
private fun StepperButton(sign: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(sign, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Normal)) }
}

/** The two buttons under the page: "Log it now" on the track colour, and "Pick for this week" twice as wide. */
@Composable
private fun Footer(state: RecipePageState) {
    val t = LocalStrings.current
    val line = MaterialTheme.appColors.barLine
    Row(
        Modifier.fillMaxWidth()
            .drawBehind { drawLine(line, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            state::logNow,
            Modifier.weight(1f).heightIn(min = 48.dp),
            enabled = !state.logging,
            shape = FooterShape,
            // Less padding, so a large font wraps "Nu loggen" between its words and not inside "loggen".
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.appColors.track, contentColor = MaterialTheme.colorScheme.onSurface),
        ) { Text(t(RecipesMsg.LOG_IT_NOW), fontWeight = FontWeight.SemiBold) }
        PickButton(state.picked, enabled = !state.picking, onClick = state::togglePick, Modifier.weight(2f).heightIn(min = 48.dp), shape = FooterShape)
    }
}

private val FooterShape = RoundedCornerShape(16.dp)
