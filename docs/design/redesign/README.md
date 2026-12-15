# The redesign of December 2026

The design the owner approved on 9 December 2026: a diary as the app's home, recipes ranked by this week's offers, a short
shopping list and progress, in the forest green style, light and dark. Issue 480 says what it is for; each screen has its
own issue.

## The screens

| Screen | Light | Dark | What it shows |
|---|---|---|---|
| Diary | `Main.dc.html` | `MainDark.dc.html` | The week's days, the kcal left in a ring, protein, fibre, carbs and fat against their targets, the day as a timeline of groups, the week's dinner picks, "Log food" |
| Log food | `Add.dc.html` | `AddDark.dc.html` | The time to log at, the search, Scan, Photo and Type for a new food, the tabs Recent, Combos and Recipes, what is picked and "Log" |
| New food | `Label.dc.html` | `LabelDark.dc.html` | The source (barcode, photo, typed), the name, the values per 100 g, one portion and what it counts, "Save only" and "Save and log one portion" |
| Recipes | `Recipes.dc.html` | `RecipesDark.dc.html` | How many dinners are picked, the stores, the order, and a card per recipe with its saving, numbers, offers and "Pick for this week" |
| Recipe | `Recipe.dc.html` | `RecipeDark.dc.html` | The photo, the saving, one serving's numbers, what eating it today leaves, the ingredients with their offers, "Log it now" and "Pick for this week" |
| Shopping | `Shopping.dc.html` | `ShoppingDark.dc.html` | What is ticked and saved, "Stock up", the list per store, an own item |
| Progress | `Progress.dc.html` | `ProgressDark.dc.html` | The trend weight and its chart, today's weighing, the week's kcal per day against the target, the averages, the advice on the target |

## How to read the files

Each file is one screen of a clickable mockup, 390 units wide, written for a design tool: the files are a source to read,
they do not open as a page in a browser by themselves.

- What is drawn is the HTML between `<x-dc>` and `</x-dc>`. Every size, distance, colour and weight is in an element's
  inline `style`.
- `{{name}}` is a value from the script at the end of the file, `<sc-for>` repeats its content for each item of a list,
  and `<sc-if>` shows its content when a value is true.
- The script at the end (`renderVals`) holds the sample data and what the mockup's buttons do. It shows which parts of a
  screen change together, such as the ring and the bars when a pick is logged. It is not code to port.
- A link between screens is an `<a href="Other.dc.html">`.

The foods, recipes, prices, offers, weights and targets in the screens are sample data, made up for the mockup.

## Colours

Each role has one value in light and one in dark. The dark screens are the light ones with every value replaced by its
dark one, and nothing else changed.

| Role | Light | Dark | Used for |
|---|---|---|---|
| Ground | `#F1F5EE` | `#0B110D` | The screen behind the cards |
| Surface | `#FFFFFF` | `#131B16` | Cards, text fields, the bottom bar |
| Text | `#111312` | `#EAF2EA` | Text and icons |
| Muted text | `#56605A` | `#9DAB9F` | Labels, units, the tabs that are not open |
| Primary | `#1B6B3C` | `#86E29B` | Filled buttons, the open tab, today, the ring, a switched-on store |
| Text on primary | `#FEFEFE` | `#06250F` | Text and icons on a primary fill |
| Green text | `#1F5C2E` | `#86E29B` | Links, a group's name, the fibre bar, the days' bars, the trend line |
| Link, pressed | `#123C1D` | `#B5F0C1` | A link under the pointer or finger |
| Soft green | `#DDF0DF` | `#183A24` | "Log" on a pick, "Picked for this week", "On list" |
| Text on soft green | `#14522C` | `#A8EDB6` | Text on a soft green fill |
| Forest | `#123F26` | `#183A24` | The dark panels: the picks bar on Recipes, the source panel of a new food |
| Text on forest | `#FDFDFD` | `#EAF2EA` | Text on a forest panel |
| Muted text on forest | `#C9D0CA` | `#B8C4BB` | The small print on a forest panel |
| Lime | `#CFF57A` | `#CFF57A` | The one accent: a link or label on a forest panel, the plus of "Log food" in light |
| Quiet fill | `#E6ECE3` | `#1F2A23` | Secondary buttons, a food not picked yet |
| Track | `#E2E9DF` | `#232E27` | The empty part of the ring and the bars, the ground of a segmented control, the divider in the Scan, Photo, Type row |
| Selected segment | `#FFFFFF` | `#3A473E` | The chosen part of a segmented control |
| Selected number | `#CDE7D2` | `#416B4B` | The amount sheet's number while the next key replaces it (`docs/design/log-ux/`; dark is the theme's text selection, the primary at 40 % over the surface) |
| Line | `#D3DCD0` | `#2A362E` | The timeline's line, a day's empty bar, the outline of a switched-off store |
| Divider | `#E7EAE5` | `#232E27` | A line between parts of a card, the chart's grid |
| Row divider | `#EEF0EC` | `#222B25` | A line between rows of a list |
| Table line | `#DDE1DC` | `#2A362E` | The lines of the label's table, a day without entries in the week's chart, a field's outline in the new-food form |
| Offer | `#8A3D00` | `#FFB877` | A deal's text, a saving |
| Offer tag | `#FFE9D1` | `#3A2410` | The ground of a saving's tag |
| Check this | `#B4610F` | `#E0943A` | The outline of a value that was read with doubt |
| Check text | `#8A4A0B` | `#E0943A` | The words of what is to check on a card: a recipe that is not ranked, and why (`docs/design/recipes-ux/`) |
| Protein | `#1D4F9C` | `#7FB0FF` | Protein's bar and number |
| Carbs | `#6B4BB3` | `#B9A2F5` | Carbs' bar |
| Fat | `#96690A` | `#E3B95A` | Fat's bar |
| Target line | `#8E978F` | `#6F7C72` | The target's dashed line and a day still going, in the week's chart |
| Weigh-in | `#A9B2AB` | `#5F6C62` | The dots of the weigh-ins in the chart |
| Picture | `#DDE5DC` | `#1F2A23` | The ground where a recipe's photo goes |

Fibre has no colour of its own: it uses green text.

In dark, the plus of "Log food" is in text on primary, since lime does not stand out on the dark primary.

A card and a field have no drawn border. In light they carry a hairline shadow, `0 0 0 1px rgba(17,19,18,0.05), 0 1px 3px
rgba(17,19,18,0.06)`; in dark `0 0 0 1px rgba(234,242,234,0.07), 0 1px 3px rgba(0,0,0,0.3)`. The bottom bar and a screen's
footer have a hairline above them, `rgba(17,19,18,0.07)` in light and `rgba(234,242,234,0.09)` in dark.

## Type

Inter, with numbers that keep their width (`tabular-nums`).

| Use | Size | Weight | Letter spacing |
|---|---|---|---|
| A screen's title | 30 | 800 | -0.025em |
| The number in the ring, the big numbers | 30 to 44 | 800 or 700 | -0.025em to -0.03em |
| A section's title | 18 | 700 | -0.015em |
| A row's name | 15 | 500 or 600 | none |
| Buttons | 14 or 15 | 600 or 700 | none |
| Numbers and details in a row | 13 or 14 | 400 to 600 | none |
| Labels and small print | 12 or 13 | 400 or 600 | none |
| The bottom bar's labels | 11 | 600, the open tab 700 | none |

## Shapes

| Element | Corner |
|---|---|
| A card | 22, a group on the timeline 20 |
| A filled button in a footer | 16 |
| A button in a row, a text field, a segmented control | 14 |
| A tag (a saving) | 8 |
| "Log food" | 26, a pill |
| A store's chip | fully round |

- Everything that is tapped is at least 44 high.
- Back and close are a bare icon, with no box around it.
- A button that only carries an icon does not occur: "Log food" has its words, and Scan, Photo and Type have theirs.
