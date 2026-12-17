# Comparing products by their macros, December 2026

The design the owner approved on 17 December 2026: a food is searched once and the products of the stores that match it
are listed with their calories, protein and fibre, so the one with the better macros is found without opening each.
Issue 674 says what it is for; each part has its own issue. It builds on the redesign in `docs/design/redesign/`: the
colours, the type, the shapes and the way to read a `.dc.html` file are in that folder's README and are not repeated
here.

## The parts

| Part | File | What it shows |
|---|---|---|
| The comparison | `Main.dc.html` | The search for a food, the products of the stores listed with calories, protein and fibre, the sorts, the switch between per 100 g and per piece, the plus that ticks up to three products, the side-by-side sheet, the product sheet with "Good", "Fine" and "Not again" |
| Where it opens from | `Entry.dc.html` | A recipe's "Add ingredient" search, which also offers the stores, and the shopping list, where every row can be compared |

Each file plays its flow by itself, with a caption in the dark bar for each moment; a press takes over from there. The
script's `frames` are the moments.

## What the owner approved

Asked on 17 December 2026: "a sort of food search that looks at the macro's of all the foods that match the result and
suggest them, based on calories, protein and fibre. An example of this would be looking for a tortilla wrap there are many
types of them but looking through them which one has the better macro's is quite difficult, it would be nice if we had
some sort of search for this that can look at both AH & Jumbo and compare them. […] this will be most usefull when
creating a recipe for example but also when just generally shopping […] since some can have amazing macro's yet taste
horrendously".

Shown these boards, the owner answered the same day: "1. This seems to be the correct direction also like the per piece
example (in this case per wrap) the only opinion I have this should only be an option when relevant per 100g should
always have the priority. 2. Investigate Jumbo first if it can also display and retrieve this nutrition info since that
will be very telling on whether we only focus on AH or on both. 3. Yes based on the calories. 4. We definetely need to
start "caching" or just storing this data and updating it every X amount of times since the last time this info was
requested."

What follows from it:

- Per 100 g (or 100 ml) is the standard and comes first. Per piece is offered only where it is relevant: the boards show
  the switch when the packs listed are counted in pieces, and not for yoghurt or rice.
- The ranking, "Best mix", is the most protein and fibre for the calories. The other sorts (protein, the fewest calories,
  fibre, price) are the reader's choice on top of it.
- What is fetched from a store is stored on the server, and fetched again when it is older than a set time at the moment
  it is asked for.
- Whether Jumbo can give the same values was to be investigated first (issue 675); the boards show both stores.

## What is the demonstration and not the app

- The dark bar above the phone, with the title, a caption and "Replay".
- The orange ring around a control: it marks the next press while the flow plays by itself.
- Every product, brand, price, weight and number: they are made up for the board, and the stores' real names for products
  differ.

## What the boards do not draw

The issues decide these:

- Loading while the stores are asked.
- A store that did not answer, while the other did.
- Nothing found for the word.
- A product without values.
- The per-piece view of a product whose piece weight is not known.
- How long a product chosen for the shopping list is kept (issue 683 waits for the owner's answers).

Dark is not drawn: every value is a role of the redesign's table and takes its dark value.

## The issues that build it

- 678: the server lists AH's products of a word with their values and stores them.
- 679: Jumbo's products in the same list.
- 680: the screen that lists the stores' products of a word with their values.
- 681: "Not again", so a product that tastes bad does not come up on top again.
- 682: from a recipe, a store's product is compared and chosen as an ingredient.
- 683: from the shopping list, a row is compared and says which product to take.
