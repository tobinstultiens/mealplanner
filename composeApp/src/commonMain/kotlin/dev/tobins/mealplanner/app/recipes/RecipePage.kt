package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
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
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.MenuAction
import dev.tobins.mealplanner.app.ui.OverflowMenu
import dev.tobins.mealplanner.app.ui.SectionHeader
import dev.tobins.mealplanner.app.ui.SubScreen
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.ui.mondayOf
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.app.ui.todayIso

/**
 * One of my recipes as its page (issue 472, `docs/design/redesign/Recipe.dc.html`): the photo, what this week's offers save,
 * a serving's kcal and macros, what eating it today leaves of the day, the ingredients for a number of servings with the
 * offer on each, and the buttons "Log it now" and "Pick for this week". An offer can be said not to be its ingredient, and
 * a line the app could not count says so and leads to linking it to a food ([onOpenMapping]). The editor ([onEdit]), cook
 * mode and the recipe's other settings ([onOpenSettings], the page they were on before) are in the menu at the top.
 * [onNotMine] is told when the recipe is not one of mine (a recipe of the bank), which has no page like this.
 */
@Composable
fun RecipePageScreen(
    api: ApiClient,
    recipeId: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenMapping: () -> Unit,
    onOpenSettings: () -> Unit,
    onNotMine: () -> Unit,
) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val frontReturns = rememberFrontReturns()
    val snackbar = remember { SnackbarHostState() }
    val memory = rememberScreenMemory()
    val server = remember(api) { api.recipePageServer() }
    val latestStrings by rememberUpdatedState(t)
    val state = remember(server, memory, recipeId) {
        RecipePageState(server, scope, memory, recipeId, { latestStrings }, PageVoice(snackbar), mondayOf(todayIso()), todayIso())
    }
    var cooking by rememberSaveable(recipeId) { mutableStateOf(false) }
    var progress by rememberSaveable(recipeId, stateSaver = CookProgress.Saver) { mutableStateOf(CookProgress()) }
    BackHandler(enabled = cooking) { cooking = false }
    KeepScreenOn(cooking)

    LaunchedEffect(state, frontReturns) { state.refresh() }
    val current = state.page
    val summary = (current as? Load.Ready)?.value?.detail?.summary
    LaunchedEffect(summary?.added) { if (summary != null && !summary.added) onNotMine() }

    if (cooking && current is Load.Ready) {
        SubScreen(summary?.title.orEmpty(), { cooking = false }, snackbar = snackbar) { padding ->
            val makes = summary?.servings?.takeIf { it > 0 }
            CookMode(current.value.detail, makes?.let { state.servings.toDouble() / it }, progress, { progress = it }, onMarkEaten = null, modifier = Modifier.padding(padding))
        }
        return
    }

    Scaffold(
        snackbarHost = { AppSnackbarHost(snackbar) },
        bottomBar = {
            Column {
                RefreshNotice(state.loaded, aboveSystemBar = false) { scope.launch { state.refresh() } }
                if (current is Load.Ready && state.hasServings) Footer(state)
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Header(
                summary?.title.orEmpty(),
                onBack,
                menu = summary?.takeIf { it.added }?.let {
                    listOf(
                        MenuAction(AppIcons.Edit, t(RecipesMsg.EDIT_RECIPE), onEdit),
                        MenuAction(AppIcons.Check, t(RecipesMsg.COOK)) { cooking = true },
                        MenuAction(AppIcons.Settings, t(RecipesMsg.RECIPE_SETTINGS), onOpenSettings),
                    )
                }.orEmpty(),
            )
            when (current) {
                Load.Loading -> LoadingState()
                is Load.Failed -> ErrorMessage(t(RecipesMsg.RECIPE_LOAD_FAILED), current) { scope.launch { state.refresh() } }
                is Load.Ready -> Body(state, current.value, onOpenMapping)
            }
        }
    }
}

/** The page's [PicksVoice] as snackbars. */
private class PageVoice(private val snackbar: SnackbarHostState) : PicksVoice {
    override suspend fun say(sentence: String) {
        snackbar.showSnackbar(sentence)
    }
}

/** The bare back arrow, the recipe's title, and the menu at the end. */
@Composable
private fun Header(title: String, onBack: () -> Unit, menu: List<MenuAction>) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        BarAction(AppIcons.Back, LocalStrings.current(CommonMsg.BACK), onBack)
        Text(title, Modifier.weight(1f).padding(horizontal = 6.dp), style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 26.sp, letterSpacing = (-0.025).em))
        if (menu.isNotEmpty()) OverflowMenu(*menu.toTypedArray())
    }
}

/** What is below the header: the photo, the numbers, what today leaves, and the ingredients. */
@Composable
private fun Body(state: RecipePageState, data: RecipePageData, onOpenMapping: () -> Unit) {
    val t = LocalStrings.current
    val serving = state.oneServing
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        recipePicture(data.detail.summary.imageUrl)?.let { RecipePhoto(it, Modifier.fillMaxWidth().aspectRatio(16f / 9f), corner = 16.dp) }
        if (state.hasServings && serving != null) {
            SavingAndCost(serving)
            OneServingCard(serving)
            state.leftToday?.let { TodayCard(it) }
        } else if (!state.hasServings) {
            // Nothing to count a serving of until the recipe says how many it makes; the editor is in the menu.
            Text(t(RecipesMsg.EDITOR_NO_SERVINGS), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IngredientsCard(state, onOpenMapping)
    }
}

/** What the week's offers save on a serving and where, and what a serving costs with them. */
@Composable
private fun SavingAndCost(serving: RecipeServing) {
    val t = LocalStrings.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            serving.biggestSaving()?.let { (saving, store) -> SavingTag(t(RecipesMsg.SAVE_AT_THIS_WEEK, formatEuro(saving, t.locale), store.shortName())) }
        }
        serving.costPerServing?.let {
            Text(t(RecipesMsg.COST_EACH, formatEuro(it, t.locale)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One serving: its kcal big, and protein, fibre, carbs and fat each under a bar in its own colour. */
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
private fun IngredientsCard(state: RecipePageState, onOpenMapping: () -> Unit) {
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
                IngredientRow(line, onOpenMapping) { offer -> state.notThisIngredient(line, offer) }
            }
        }
    }
}

/**
 * One ingredient: its name and the offer on it on the left, its amount on the right. Under them is the way to say the offer
 * is not this ingredient, or, for a line the app could not count, to link it to a food.
 */
@Composable
private fun IngredientRow(line: PageLine, onOpenMapping: () -> Unit, onNotThis: (RecipeOffer) -> Unit) {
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
        if (line.uncounted) {
            Text(t(RecipesMsg.LINE_NOT_COUNTED), style = MaterialTheme.typography.bodySmall, color = colors.checkThis)
            TextButton(onClick = onOpenMapping, Modifier.heightIn(min = 44.dp)) { Text(t(RecipesMsg.LINK_TO_FOOD), style = MaterialTheme.typography.bodySmall) }
        }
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
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.appColors.track, contentColor = MaterialTheme.colorScheme.onSurface),
        ) { Text(t(RecipesMsg.LOG_IT_NOW), fontWeight = FontWeight.SemiBold) }
        PickButton(state.picked, enabled = !state.picking, onClick = state::togglePick, Modifier.weight(2f).heightIn(min = 48.dp), shape = FooterShape)
    }
}

private val FooterShape = RoundedCornerShape(16.dp)
