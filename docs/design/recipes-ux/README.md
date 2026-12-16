# The recipes screens, December 2026

The design the owner approved on 16 December 2026: the account's recipes are found, managed and created from the Recipes
tab itself. Issue 532 says what it is for; each flow has its own issue. It builds on the redesign in
`docs/design/redesign/`: the colours, the type, the shapes and the way to read a `.dc.html` file are in that folder's
README and are not repeated here. The bar with "Undo" and the way a flow is shown are those of `docs/design/log-ux/`.

## The flows

| Flow | File | Issue | What it shows |
|---|---|---|---|
| The tab | `Main.dc.html` | 533 | The title "Recipes" with "New recipe"; the three parts "This week", "My recipes" and "Bank"; the list with its search and filters; the bank with "Add"; the sheet with the ways to start a recipe |
| A new recipe | `New.dc.html` | 534, 536, 537, 538 | The paste screen; the editor with one row per ingredient, a row that is not counted, the field that adds a line and the footer with the numbers per serving; the sheet "Which food is …?"; the saved recipe |
| A recipe | `Recipe.dc.html` | 535 | The page with "Edit" and the menu in its header, the rating, the ingredients and the steps; the menu with "Duplicate", "Cook", "Not a meal" and "Delete"; the bar with "Undo"; the list after a delete |
| Which offers go in the request | `Ask.dc.html` | 573 | The screen of "Ask Claude or ChatGPT" with the card "This week's offers in the request" under the servings: "Foods I use", "All offers" and "None" in one row, the line that says what the chosen one gives and how many, and the request below changing with it; the bar after "Copy the request" |

Each file holds a whole flow: its screens are the parts inside `<sc-if>`, and the script's `step` says which one shows.
`Ask.dc.html` has one screen, whose choice the script's `step` changes.

## What is the demonstration and not the app

- The dark bar above the phone, with the flow's title, a caption and "Replay".
- The orange ring around a control: it marks the next press while the flow plays by itself.
- The letter in a row's square in "My recipes" stands for the recipe's photo; a recipe without one shows the picture
  ground.
- "This week" is drawn shortened, with two cards, the stores as plain chips and the order as one word. It stays as
  `docs/design/redesign/Recipes.dc.html` draws it, without that file's title, its line of explanation and its "All my
  recipes".
- In `Recipe.dc.html`, "Edit" only changes the caption: in the app it opens the editor of `New.dc.html`, filled in.
- In `Ask.dc.html`, "Share" shows the bar of "Copy the request": in the app it opens the share sheet. The request's offers
  and the "214" offers of the week are sample data too.

The recipes, foods, prices and numbers are sample data, made up for the mockup.

## The form of a pasted recipe

"Read it" reads any recipe text by rules: the first line is the name, a line such as "Serves 2" gives the servings, each
line that starts with an amount is an ingredient, the rest are the steps. A text that starts with the line below is read
by this fixed form with no guessing; it is the form a chat assistant is asked to answer in (issue 539):

```
MEAL PLANNER RECIPE
Name: Coconut chicken with spinach
Serves: 2
Time: 50 min

Ingredients:
700 g chicken thigh fillet
400 ml coconut milk
1 bunch coriander

Steps:
1. Brown the chicken in a heavy pan.
2. Add the coconut milk, cover and cook gently for 40 minutes.
```

One ingredient a line: an amount, a unit, the food's plain name. Numbers of kcal or macros in a text are not read: the app
counts them from its foods.

## What differs from the redesign

- The tab's title is "Recipes", and "This week" is one of three parts.
- A recipe's page has "Edit" and a three-dot menu in its header, the rating and the steps; the screen "Recipe settings"
  is gone.
- A row that is not counted, and a recipe that is not ranked, say so in the check colour (`#8A4A0B` on white here; the
  role "Check this" in dark).
- A filled star is primary, an empty one the line colour.

Dark is not drawn: every other value is a role of the redesign's table and takes its dark value.

## Approved in words, not drawn

- "Ask Claude or ChatGPT", last in the New recipe sheet (issue 539): the app shows and shares a request with the form above,
  and a recipe in the form copied from the answer opens in the editor, not saved, when the app comes back to the front after
  the request (on Android; in the browser by "Paste a recipe"). The screen of the request is the paste screen's kind: the
  title with the cross, a line of what to do, the servings, the request, and "Copy the request" and "Share". Which of the
  week's offers the request lists (issue 573) is drawn in `Ask.dc.html`, approved on 16 December 2026; the board's wording
  is the English, and the Dutch, the look in dark mode and the line while there are no offers follow the app's patterns.

## Left as it is

Selecting several recipes, the choice of the cooking site, and cook mode are not drawn and stay. Issue 532 lists the
choices the owner did not make.
