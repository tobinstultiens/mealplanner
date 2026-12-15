# Faster logging, December 2026

The design the owner approved on 15 December 2026: logging a food costs fewer actions. Issue 520 says what it is for and
holds the measured counts; each flow has its own issue. It builds on the redesign in `docs/design/redesign/`: the colours,
the type, the shapes and the way to read a `.dc.html` file are in that folder's README and are not repeated here.

## The flows

| Flow | File | Issue | What it shows |
|---|---|---|---|
| Diary | `Main.dc.html` | 522, 523 | "Usual around 16:00" between the day's numbers and the timeline, each row with "Log"; the bar with "Undo" after logging; the scan button beside "Log food" |
| Scanner | `Scan.dc.html` | 523 | The camera on the first press, with the day and time, a torch, close and "Type the number instead"; the sheet for a product the account has; the foods waiting after "Add, scan next" |
| Search | `Search.dc.html` | 521, 527 | Log food with the search focused and the keyboard up, the day beside the time, the usual foods first; "+" on a row; the amount sheet; what is picked and "Log at" above the keyboard |
| An entry, a meal | `Entry.dc.html` | 524 | The amount sheet of an entry with "Remove", "Move, copy" and "Save"; the menu of a meal; the bar with "Undo" |

Each file holds a whole flow: its screens are the parts inside `<sc-if>`, and the script's `step` says which one shows.

## What is the demonstration and not the app

- The dark bar above the phone, with the flow's title, a caption and "Replay".
- The orange ring around a control: it marks the next press while the flow plays by itself.
- The drawn keyboard in `Search.dc.html` and the drawn pack with a barcode in `Scan.dc.html`: they stand for the platform's
  keyboard and the camera's picture. The number keys inside the amount sheet are the app's own.
- The diary in `Scan.dc.html`, `Search.dc.html` and `Entry.dc.html` is shortened; the diary is as in
  `docs/design/redesign/Main.dc.html` with the additions of `Main.dc.html` here.

The foods, amounts and numbers are sample data, made up for the mockup.

## The amount sheet

One sheet serves a food in the search, a scanned product and an entry in the diary.

- It opens with the amount of last time, selected: the first key replaces it, a later key adds to it.
- It has its own number keys, so the platform's keyboard does not open.
- The units are grams and the food's portion; choosing one puts in that unit's usual amount, selected again.
- The kcal follows every key.
- From the search its buttons are "Add to the meal" and "Log at <time>"; for an entry "Remove", "Move, copy" and "Save".

The scanner's sheet is the short form of it: less and more in place of the keys, since a scanned product is mostly one
pack, one bar or one portion.

## What differs from the redesign

- Two buttons carry only an icon, which the redesign did not have: the round scan button beside "Log food", and the
  three dots of a meal's menu. Both have a spoken name. "+" on a row was there already.
- "Usual around <hour>" is a new section of the diary and the first part of Log food's first list.
- The bar with "Undo" is new: its ground is the text colour, its words are the text on forest, its action is lime.
- The selected number's ground, `#CDE7D2`, and the red of "Remove", `#8A1F1F`, are light values; in dark they take the
  theme's selection and error colours.

Dark is not drawn: every other value is a role of the redesign's table and takes its dark value.

## Approved in words, not drawn

- "Save and log" on a new food works with a name and kcal, and asks the amount in the amount sheet (issue 525).
- A long press on the app's icon opens the scanner or Log food (issue 526).

## Left as it is

The design drew Log food with the keyboard up and left out the tabs, the row Scan, Photo, Type and the hour stepper. They
stay; the scan icon drawn inside the search field is left out, since the row has Scan. Issue 520 lists these and the other
choices the owner did not make.
