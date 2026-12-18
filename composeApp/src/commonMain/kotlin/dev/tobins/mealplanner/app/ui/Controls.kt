package dev.tobins.mealplanner.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/*
 * The controls of the redesign (docs/design/redesign/README.md): a card and a field have rounded corners and a
 * hairline shadow instead of a drawn border, a primary button is filled green, a secondary button has a quiet
 * fill. Screens use these instead of Material's Card, Button, OutlinedButton and OutlinedTextField, so the look
 * is decided here once.
 */

/**
 * The hairline shadow of a card or a field: a 1 px ring in a faint colour around [shape] and a soft drop just
 * below it, both from the theme's [AppColors]. Drawn behind the element, as a shadow is, never as a border.
 */
@Composable
fun Modifier.hairlineShadow(shape: Shape): Modifier {
    val colors = MaterialTheme.appColors
    return drawBehind {
        val px = 1.dp.toPx()
        grown(shape, px, 0f, colors.ring)
        grown(shape, px, px, colors.drop.copy(alpha = colors.drop.alpha * 0.5f))
        grown(shape, 2 * px, 1.5f * px, colors.drop.copy(alpha = colors.drop.alpha * 0.25f))
    }
}

/** Fills [shape] enlarged by [grow] on every side and moved down by [down]. */
private fun DrawScope.grown(shape: Shape, grow: Float, down: Float, color: Color) {
    translate(left = -grow, top = -grow + down) {
        drawOutline(shape.createOutline(Size(size.width + 2 * grow, size.height + 2 * grow), layoutDirection, this), color)
    }
}

/** What a box of the label's table is outlined for: no outline, nothing to say, a value to check, a value that keeps saving off. */
enum class Outline { NONE, TABLE, CHECK, ERROR }

/**
 * The 1 px outline of a box of the new-food form's table (`Label.dc.html`): the table's line, the "check this" colour of a
 * value read with doubt, or the error colour. Drawn around [shape], inside the box.
 */
@Composable
fun Modifier.tableOutline(shape: Shape, kind: Outline): Modifier {
    val color = when (kind) {
        Outline.NONE -> return this
        Outline.TABLE -> MaterialTheme.appColors.tableLine
        Outline.CHECK -> MaterialTheme.appColors.checkThis
        Outline.ERROR -> MaterialTheme.colorScheme.error
    }
    return border(1.dp, color, shape)
}

/**
 * The aiming frame of the diary's scanner (issue 523, `docs/design/log-ux/Scan.dc.html`): a 2 dp line in lime around
 * [shape], the one accent on the camera's dark ground.
 */
@Composable
fun Modifier.aimingFrame(shape: Shape): Modifier = border(2.dp, MaterialTheme.appColors.lime, shape)

/**
 * The 1 dp outline of a quiet button on the scanner's dark ground ("Type the number instead", `Scan.dc.html`), in the
 * theme's outline, where a filled button would weigh as much as the camera's frame.
 */
@Composable
fun Modifier.quietOutline(shape: Shape): Modifier = border(1.dp, MaterialTheme.colorScheme.outline, shape)

/**
 * The 1 dp outline of a quiet button on a forest panel ("Save to my foods" on the scanned product, issue 709,
 * `docs/design/compare-products/Scan.dc.html`): the panel's text at a third of its strength.
 */
@Composable
fun Modifier.forestOutline(shape: Shape): Modifier = border(1.dp, MaterialTheme.appColors.onForest.copy(alpha = 0.35f), shape)

/** A card: the theme's medium corners (22), the surface colour and the hairline shadow, no border. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    colors: CardColors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Card(modifier.hairlineShadow(shape), shape = shape, colors = colors, content = content)
}

/**
 * A primary button: filled green with light text, 14 corners, at least 44 high. [contentPadding] is Material's unless a
 * button of half the width needs its words to keep their line (the amount sheet's).
 */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    Button(onClick, modifier.heightIn(min = 44.dp), enabled, shape = MaterialTheme.shapes.small, contentPadding = contentPadding, content = content)
}

/** A secondary button: the quiet fill with ordinary text, 14 corners, at least 44 high; [contentPadding] as [PrimaryButton]'s. */
@Composable
fun SecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick,
        modifier.heightIn(min = 44.dp),
        enabled,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = contentPadding,
        content = content,
    )
}

/**
 * A soft button: the soft green fill with its own text, 14 corners, at least 44 high; for a small action in a row that
 * should not weigh as much as a primary one, such as "Log" on a pick.
 */
@Composable
fun SoftButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.appColors
    Button(
        onClick,
        modifier.heightIn(min = 44.dp),
        enabled,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(containerColor = colors.softGreen, contentColor = colors.onSoftGreen),
        contentPadding = PaddingValues(horizontal = 18.dp),
        content = content,
    )
}

/**
 * What a text field asks of the keyboard at the start of what is typed. Every text field says which of the two it is, so that
 * none is left to the framework's default (`TextFieldsSayTheirKeyboardTest` reads the screens): [Sentence] for what is a name
 * or a sentence (a recipe's, a food's, a group's, a step, a note, a shopping item), the keyboard starts with a capital;
 * [Plain] for the rest (a search, an ingredient line with its amount, a tag, an address, a barcode, a number), the keyboard
 * stays as it is. A field adds its keyboard type and action with `.copy(...)`. What is typed is saved as typed.
 */
object Typing {
    val Sentence = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    val Plain = KeyboardOptions.Default
}

/**
 * A text field without an outline: the surface colour, 14 corners and the hairline shadow around the field
 * (not around its [supportingText], which sits below it). Focus shows as a line in the primary colour under
 * the text and an error as one in the error colour, so neither depends on the shadow alone. [onCard]: the field sits
 * inside a card, where the surface colour and its shadow would vanish; it has the quiet fill and no shadow instead.
 * [description] names a field that has no label of its own (its label stands above it) for a screen reader. [fillHeight]:
 * the field is as tall as the height [modifier] gives it (the paste screen's), not as its text.
 */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onCard: Boolean = false,
    fillHeight: Boolean = false,
    description: String? = null,
    enabled: Boolean = true,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    minLines: Int = 1,
) = FieldWithSupport(modifier, supportingText, isError, onCard, fillHeight) { fieldModifier, shape, colors ->
    TextField(
        value, onValueChange, description?.let { fieldModifier.semantics { contentDescription = it } } ?: fieldModifier, enabled = enabled, label = label, placeholder = placeholder, suffix = suffix,
        isError = isError, visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions, singleLine = singleLine, minLines = minLines, shape = shape, colors = colors,
    )
}

/** [AppTextField] over a [TextFieldValue], for a field that keeps its own cursor. */
@Composable
fun AppTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
) = FieldWithSupport(modifier, supportingText, isError) { fieldModifier, shape, colors ->
    TextField(
        value, onValueChange, fieldModifier, enabled = enabled, label = label, isError = isError,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine,
        shape = shape, colors = colors,
    )
}

/** The field made by [field] with its shadow, and the [supportingText] below it in the muted or the error colour. */
@Composable
private fun FieldWithSupport(
    modifier: Modifier,
    supportingText: @Composable (() -> Unit)?,
    isError: Boolean,
    onCard: Boolean = false,
    fillHeight: Boolean = false,
    field: @Composable (Modifier, Shape, TextFieldColors) -> Unit,
) {
    val shape = MaterialTheme.shapes.small
    val surface = if (onCard) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer
    val colors = TextFieldDefaults.colors(
        focusedContainerColor = surface,
        unfocusedContainerColor = surface,
        disabledContainerColor = surface,
        errorContainerColor = surface,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
    )
    Column(modifier) {
        val box = Modifier.fillMaxWidth().let { if (fillHeight) it.weight(1f) else it }.defaultMinSize(minHeight = 44.dp)
        field(if (onCard) box else box.hairlineShadow(shape), shape, colors)
        supportingText?.let { text ->
            val color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            CompositionLocalProvider(LocalContentColor provides color) {
                ProvideTextStyle(MaterialTheme.typography.bodySmall) {
                    Column(Modifier.padding(start = Spacing.InsideCard, top = Spacing.Tight)) { text() }
                }
            }
        }
    }
}

/** The bottom bar: the surface colour with a hairline above it. */
@Composable
fun AppNavigationBar(content: @Composable RowScope.() -> Unit) {
    val line = MaterialTheme.appColors.barLine
    NavigationBar(
        Modifier.drawBehind { drawLine(line, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) },
        content = content,
    )
}

/** One tab of the bottom bar: the open one in the primary colour on soft green, the others muted. */
@Composable
fun RowScope.AppNavigationBarItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = icon,
        label = label,
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    )
}
