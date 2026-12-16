# Building a recipe, December 2026

The design the owner approved on 16 December 2026: a recipe is built on one screen that counts while it is built.
Issue 636 says what it is for; each part has its own issue. It builds on the redesign in `docs/design/redesign/`: the
colours, the type, the shapes and the way to read a `.dc.html` file are in that folder's README and are not repeated
here. It replaces the editor that `docs/design/recipes-ux/New.dc.html` draws; the paste screen and the sheet "Which food
is …?" of that file stay.

## The parts

Both files are the same screen: the first its top, the second further down.

| Part | File | Issue | What it shows |
|---|---|---|---|
| The numbers and the ingredients | `Main.dc.html` | 638, 639, 640 | The name; the numbers card with "One serving" and "Whole recipe", the calories, the four macro tiles, the servings and the line of the day; the ingredients card with a row's amount, calories and share, "Add ingredient" and "Paste a list"; the search sheet with the row that adds a typed amount and food in one press; the amount sheet for adding and for changing or removing a row |
| The steps and the rest | `Steps.dc.html` | 641 | The slim bar that keeps the numbers in view; the steps as numbered rows with the field for the next one and a step opened for "Move up", "Move down" and "Remove"; the time as five choices; the photo and the tags; the footer with the steps and the time; the sheet after Save |

Each file plays its flow by itself: the script's `frames` are its moments, and a press takes over from there.

## What is the demonstration and not the app

- The dark bar above the phone, with the title, a caption and "Replay".
- The orange ring around a control: it marks the next press while the flow plays by itself.
- The line "Steps, time and photo are further down" in the first file's footer, and the cross of the second file: they
  lead from one board to the other. In the app the screen scrolls, and the footer's second line is the one of
  `Steps.dc.html`.
- The slim bar of `Steps.dc.html` is what stays of the numbers card once it is scrolled out of sight.
- The rule that reads "400 ml coconut milk" in the search field is a few lines for the mockup; the app reads a typed line
  as it does now.
- The seven foods, their portions and the target of 2,100 kcal a day.

The recipes, foods and numbers are sample data, made up for the mockup.

## What the numbers are

- The card shows one serving, or the whole recipe after a press; the servings divide it.
- A row's share is its part of the recipe's calories.
- The line of the day sets one serving against the account's calorie target.

## Left as it is

Groups of ingredients and their dialog, a row that is not counted and its sheet, "Paste a recipe", "Copy one of mine" and
"Ask Claude or ChatGPT" as ways in, and the choice of meals are not drawn and stay. Dark is not drawn: every value is a
role of the redesign's table and takes its dark value. Issue 636 lists the choices the owner did not make.

A second way to build a recipe, in four steps with Next and Back, was shown beside this one and not chosen.
