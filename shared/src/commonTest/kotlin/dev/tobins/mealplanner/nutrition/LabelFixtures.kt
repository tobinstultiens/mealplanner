package dev.tobins.mealplanner.nutrition
import dev.tobins.mealplanner.nutrition.LabelNutrient.CARBS
import dev.tobins.mealplanner.nutrition.LabelNutrient.ENERGY
import dev.tobins.mealplanner.nutrition.LabelNutrient.FAT
import dev.tobins.mealplanner.nutrition.LabelNutrient.FIBRE
import dev.tobins.mealplanner.nutrition.LabelNutrient.PROTEIN
import dev.tobins.mealplanner.nutrition.LabelNutrient.SALT
import dev.tobins.mealplanner.nutrition.LabelNutrient.SATURATED_FAT
import dev.tobins.mealplanner.nutrition.LabelNutrient.SUGARS
/*
 * The recognised text of real nutrition tables (issue 470), as Tesseract 5 (tessdata_fast, Dutch and English) made it of the
 * picture of the table on Open Food Facts, uncorrected: a grey picture 2400 pixels wide, read once as a single column of
 * text (page segmentation 4) and once as a single block (6). The source of each is the product's barcode at
 * openfoodfacts.org. The pictures are not kept here. [LabelFixture.shows] is what the table really shows.
 */

/** One table: what its picture shows, and what the rules have read of it so far, which the test keeps from getting worse. */
class LabelFixture(
    val barcode: String,
    val language: String,
    val perMl: Boolean,
    /** What the table really shows, per 100 g or 100 ml; energy in kcal (from the kJ when the table has no kcal). */
    val shows: Map<LabelNutrient, Double>,
    /** How many of [shows] the rules read right, without doubt or with. */
    val readRight: Int,
    /** Values the rules read wrongly and without doubt, because the recogniser's text is wrong there: listed so that no new one appears unseen. */
    val readWrongly: Set<LabelNutrient>,
    /** What the recogniser made of the picture, one text per setting. */
    val texts: List<String>,
)

val labelFixtures: List<LabelFixture> = listOf(
    LabelFixture(
        barcode = "3046920028363",
        language = "English",
        perMl = false,
        shows = mapOf(ENERGY to 578.0, FAT to 46.0, SATURATED_FAT to 27.0, CARBS to 22.0, SUGARS to 15.0, PROTEIN to 12.5, SALT to 0.0125),
        readRight = 6,
        readWrongly = setOf(),
        texts = listOf(
            """
NUTRITION INFORMATION
Servings per pack: 5
Serving size: 20g (per row)

Average quantity: per 100g

Energy
Protein
Fat, total
- saturated
Carbohydrate
- sugars
Sodium
""",
            """
NUTRITION INFORMATION
Servings per pack: 5
Serving size: 20g (per row)
Energy 484kJ | 2420k)
Protein 2.58 12.5g
Fat, total 9.22) 46.0g
- saturated 5.42 27.0g
Carbohydrate 4 Ag 22.0g
- Sugars 3.0g 15.0g
Sodium Img 5mg
""",
        ),
    ),
    LabelFixture(
        barcode = "3046920029780",
        language = "Dutch",
        perMl = false,
        shows = mapOf(ENERGY to 610.0, FAT to 48.0, SATURATED_FAT to 29.0, CARBS to 33.0, SUGARS to 29.0, PROTEIN to 6.9, SALT to 0.01),
        readRight = 4,
        readWrongly = setOf(),
        texts = listOf(
            """
RRA

Lute te n: Kakaom asse, Zuc ker, Ingrédients: pate de cacao, sucre,

Kakaobutter, Emulgator (Soja- beurre de cacao, émulsifiant
lecithin), Vanille. (lécithine de soja), vanille.
Kann Haselniisse, Mandeln Peut contenir des noisettes, des
und andere Schalenfrüchte, amandes et d'autres fruits a
Mitch enthalten. coque, du lait.

> Extra fine dark chocolate ©) Extra fijne donkere chocolade
oude solids: 70% minimum Cacao: 70% minimum
Ingredients: cocoa mass, sugar, Ingrediënten: cacaomassa, suiker,
cocoa butter, emulsifier (soya cacaoboter, emulgator (soja-
lecithin), vanilla. lecithine), vanille.

May contain hazelnuts, Kan hazelnoten, amandelen,
almonds, other nuts and milk. andere noten en melk bevatten.

NUTRITION INFORMATION PER 100g:

Energie / energy / énergie / energie 2528 kJ / 610 kcal
Fett / fat / matiéres grasses / vetten

- davon gesattigte Fettsauren / of which saturates /

ae 29g
dont saturées / waarvan verzadigde vetzuren
Kohlenhydrate / carbohydrate / glucides /

5 33 g

koolhydraten
- davon Zucker / of which sugars / dont sucres / 29
waarvan suikers 8

Fiweils / protein / protéines / eiwitten
Salz/ salt / sel / zout 0,01 g

Vertrieb durch: Lindt & Sprüngli
(Austria) Ges.m.b.H., Hietzinger
MANUFACTURED BY: Hauptstrafse A, AT-11 30 Wien /
LINDT & SPRONGLI GMBH Lindt & Sprüngli (Schweiz) AG,
52072 AACHEN GERMANY AET Seestrasse 204, CH-8802
Kilchberg / Distributed by: Lindt &
Sprüngli (UK) Ltd., 4 New Square,
Feltham, Middlesex, TW14 8HA /
Republic of Ireland: PO BOX
13038, Dublin 18 / Imported by:
Lindt & Spriingli (South Africa)
(Pty) Lid, 4 Bree Street, Cape

QUALITY GUARANTEE
CHOCOLADEFABRIKEN LINDT & SPRONGLI AG

LINDT SUSTAINABILITY
www.lindt.com

Mindestens haltbar bis Ende / Best Fawn 8001, ZA / Geïmporteerd
before end /A consommer de pré- door/Importée par: Lindt &
férence avant fin / Ten minste Sprang (Benelux) B.V., Postbus
houdbaar tot einde: 261, 3000 AG, Rotterdam

06/2027 5
| 4876 59

Kühl und trocken lagern.

store in a cool and dry place.

Conserver au frais et au sec.
Koel en droog bewaren.

100g NET @ EE ©
""",
            """
Zutaten: Kakaomasse, Zucker, Ingredients: pate de cacao, sucre,
Kakaobutter, Emulgator (Soja- beurre de cacao, émulsifiant
lecithin), Vanille. (lécithine de soja), vanille.
Kann Haselniisse, Mandeln Peut contenir des noisettes, des
und andere Schalenfrüchte, amandes et d'autres fruits a
Mitch enthalten. coque, du lait.
© Extra fine dark chocolate ©) Extra fijne donkere chocolade
Cocoa solids: 70% minimum Cacao: 70% minimum
Ingredients: cocoa mass, sugar, Ingrediënten: cacaomassa, suiker,
cocoa butter, emulsifier (soya cacaoboter, emulgator (soja-
lecithin), vanilla. lecithine), vanille.
May contain hazelnuts, Kan hazelnoten, amandelen,
almonds, other nuts and milk. andere noten en melk bevatten.
NUTRITION INFORMATION PER 100g:
Energie / energy / énergie / energie 2528 kJ / 610 kcal
Fett / fat / matières grasses / vetten
- davon gesattigte Fettsauren / of which saturates / 59
dont saturées / waarvan verzadigde vetzuren 5
Kohlenhydrate / carbohydrate / glucides /
; 33 g
koolhydraten
- davon Zucker / of which sugars / dont sucres / 29
waarvan suikers 8
Fiweils / protein / protéines / eiwitten
Salz/ salt / sel / zout 0,01 g
EE ce Vertrieb durch: Lindt & Spriingli
CHOCOLADEFABRIKEN LINDT & SPRONGLI AG (Austria) Ges.m.b.H., Hietzinger
ee Hauptstrafke 1A, AT-1130 Wien /
MANUFACTUKED BY: . , F es .
LINDT & SPRUNGLI GMBH Lindt & Sprüngli (Schweiz) AG,
52072 AACHEN GERMANY An, 9cestrasse 204, CH-8802
[INDT SUSTAINABILITY > Kilchberg / Distributed by: Lindt &
www.lindt.com ge) °prüngli (UK) Ltd., 4 New Square,
See Feltham, Middlesex, TW14 8HA /
Republic of Ireland: PO BOX
13038, Dublin 18 / Imported by:
Lindt & Spriingli (South Africa)
(Pty) Lid, 4 Bree Street, Cape
Mindestens haltbar bis Ende / Best Fawn 8001, ZA / Geïmporteerd
before end /A consommer de pré- door/Importée par: Lindt &
férence avant fin / Ten minste Sprüngli (Benelux) B.V., Postbus
houdbaar tot einde: 261, NL-3000 AG, Rotterdam
ro
06/2027 5
L4876 59
Kuhl und trocken ager,
store in a cool and dry place.
Conserver au frais et au sec. 37046920" 029780
Koel en droog bewaren. r “
""",
        ),
    ),
    LabelFixture(
        barcode = "3159470001424",
        language = "English",
        perMl = false,
        shows = mapOf(ENERGY to 334.0, FAT to 3.5, SATURATED_FAT to 0.7, CARBS to 48.0, SUGARS to 18.0, FIBRE to 27.0, PROTEIN to 14.0, SALT to 0.95),
        readRight = 4,
        readWrongly = setOf(),
        texts = listOf(
            """
NUTRITION INFORMATION

{100 /
100 ce) PRE Hibs ARI
Energie / Valore energetico / Valor | 1400k) 560k}

energético / Energia / Energi / 334kcal 134kcal 77°
Energiaa / Evépysta

Matières grasses / Vetten /Grassi/ | 3.59 1.49 2%
Grasas / Lípidos-/ Fett / Rasvaa /
Amapá |

dont acides gras saturés / 0.79 0.3q 1%

waarvan verzadigde vetzuren / dj
cui acidi grassi saturì / de las
cuales saturadas / dos quais
saturados / davon gesättigte
Fettsduren / varav mattat fett /
josta tyydyttynyttä / ek tay
OTtolwv KOpEguéva

Glucides / Koolhydraten / 489 190
Carboidrati / Hidratos de carbono /
Kohlenhydrate / Kolhydrat /
Hillinydraatteja / YSatavepakec
dont sucres / waarvan suikers /di| 189 7.29 8%
cul zuccheri / de los cuales
azucares / dos quais acúcares /
davon Zucker / varav sockerarter /
joista sokereita / €k twv oTtolWy
gäkyapa

’, Fibres alimentaires / Vezels /Fibre/| 279 11g
Fibra alimentaria / Fibra /

Ballaststoffe / Fiber /

Ravintokuitua / Ouukéc Twee

Protéines / Eiwitten / Proteine / 149 5.69
Proteinas / Eiweif / Protein /
Protelinia / Nowtetvn

sel / Zout/ Sale /Sal/Salz/Salt/ | 0.95q 0.389 6%
Suolaa / Akátt

Vitamines / Vitaminen /
Vitamine / Vitaminas /
Vitaminer / Vitamiineja /
Bitaplvec:

D / Vitamina D/ Vitamin D /
D-Vitamiinia / Birauivn D
Thiamine (B1) / Tiamina (B1) / 0.69mg 63% }0,28mg 25%
Thiamin / Tiamin / Tiamiinia /
Osvautvn (B1)

Riboflavine (B2) / Riboflavina (B2)/ }0.88mq 63%10.35mq 25%
Riboflavin / Riboflaviinia /
PiBowAaBivn (82)
Niacine (B3/PP) / Niacina (B3) / 10mg 63%} 4.0mg 25%
Niacin / Niasiinia / Ntaotun (B3)
B6 / Vitamina B6 / Vitamin B6 / 0.388mq 63%|0.35mg 25%
Bitayivn B6

Acide folique {B9) / Foliumzuur /
Acido folico / Acido félico (B9) /
Folsdure / Folsyra / Foolihappoa /
DOAKO OFU

B12/ Vitamina B12 /VitaminBi2/ | 1.6uq 6396) 0.63uq 25%
Bitaulvn B12

2500 12594 100g 50%} (

Sels minéraux / Mineralen /
Minerali / Minerales / Minerais /
Mineralstoffe / Mineraler /
Kivennäisaineita / MétaAAa:

Fer /Ijze/Ferro/Hierro/Eisen/ | &.8mg 63%) 3.5mg 25%
Jarn./ Rautaa / L{Snpoc
""",
            """
NUTRITION INFORMATION
{100 /
| £100 a BR pap Js AR
Energie / Valore energetico / Valor | 1400k) 560k!
energético / Energia / Energi / 334kcal 134kcal 77°
_ Energiaa / Evépyeta
Matières grasses / Vetten /Grassi/ | 3.59 1.49 2%
Grasas / Lípidos-/ Fett / Rasvaa /
Amapá |
dont acides gras saturés / 0.79 0.3q 1%
waarvan verzadigde vetzuren / di
cui acidi grassi saturì / de las
cuales saturadas / dos quais
saturados / davon gesättigte
Fettsduren / varav mattat fett /
josta tyydyttynyttä / ek tay
OTtolwv KOpEguéva
Glucides / Koolhydraten / 489 190
Carboidrati / Hidratos de carbono /
Kohlenhydrate / Kolhydrat /
Hillinydraatteja / YSatavepakec
dont sucres / waarvan suikers /di| 189 7.29 8%
cul zuccheri / de los cuales
azucares / dos quais acúcares /
davon Zucker / varav sockerarter /
joista sokereita / €k twv oTtolWy
gäkyapa
’, Fibres alimentaires / Vezels /Fibre/| 279 11g
Fibra alimentaria / Fibra /
Ballaststoffe / Fiber /
Ravintokuitua / Ouukéc Twee
Protéines / Eiwitten / Proteine / 149 5.60
Proteinas / Eiweif / Protein /
Protelinia / Nowtetvn
sel / Zout/ Sale /Sal/Salz/Salt/ | 0.95q 0.389 6%
Suolaa / Akátt
Vitamines / Vitaminen /
Vitamine / Vitaminas /
Vitaminer / Vitamiineja /
Bitaplvec:
D / Vitamina D / Vitamin D / 6.319 126% 2,540 50%
D-Vitamiinia / Birauivn D
Thiamine (B1) / Tiamina (B1) / 0.69mg 63% }0,28mg 25%
Thiamin / Tiamin / Tiamiinia /
Osvautvn (B1)
Riboflavine (B2) / Riboflavina (B2)/ }0.88mq 63%10.35mq 25%
Riboflavin / Riboflaviinia /
PiBowAaBivn (82)
Niacine (B3/PP) / Niacina (B3) / 10mg 63%} 4.0mg 25%
Niacin / Niasiinia / Ntaotun (B3)
B6 / Vitamina B6 / Vitamin B6 / 0.388mq 63%|0.35mg 25%
Bitayivn B6
Acide foligue {B9) / Foliumzuur / 25010 12594 100g 50%}
Acido folico / Acido félico (B9) /
Folsdure / Folsyra / Foolihappoa /
DOAKO OFU
B12/ Vitamina B12 /VitaminBi2/ | 1.6uq 6396) 0.63uq 25%
Bitaulvn B12
Sels minéraux / Mineralen /
Minerali / Minerales / Minerais /
Mineralstoffe / Mineraler /
Kivenndisaineita / MétaAAa:
Fer /Ijze/Ferro/Hierro/Eisen/ | &.8mg 63%) 3.5mg 25%
Jarn./ Rautaa / L{Snpoc
""",
        ),
    ),
    LabelFixture(
        barcode = "4056489682677",
        language = "Dutch",
        perMl = false,
        shows = mapOf(ENERGY to 725.0, FAT to 71.4, SATURATED_FAT to 6.8, CARBS to 4.2, SUGARS to 4.1, FIBRE to 10.0, PROTEIN to 11.5, SALT to 0.01),
        readRight = 2,
        readWrongly = setOf(),
        texts = listOf(
            """
waarvan verzadigde vetzuren/dont acides gras

davon einfach ngst erde er oden as mano tatu 179

davon menrfach wa esate ae vetzuren/dont oxides gras polyinsaturts/

Koolhydraten/Glucides/Kohlenhy

waarvan suikers/dont sucres/davon Zu
Vezels/Fibres alimentaires/Ballaststoffe
Zout/Sel/Salz

RI (reference intake) = Referentie-inname van een volwassene (8400 k}/2000 keal)/Apport de

éférence pour un adutte-type (8400 2/2000 kcal) (AR)/Referenzmenge flr einen durchschnittiichen
rwachsenen (8400 k}/2000 kcal)
""",
            """
BA 4 Valeurs nutritionnelles moyennes / Nährwerte
waarvan verzadigde vetzuren/dont a gn davon gesdttigte Fettsduren 6,89 209
waarvan enkelvoudige nae gras mono-insaturés/
davon einfach ungesättigte 39.09 17g
waarvan vetzuren /dont ockées gras polyinsaturés/
davon mehfoch unpesliign Felaamen ai _ 25.49 ie 769

iba bp Stone oe kn TE: ig] > eae

Verels/Fibres alimentaires/Ballaststoffe 10,09 _ 3,0g

Eiwitten/Protéines/Eiweig | Nigt asl

Zout/Sel/Salz 0,01g <0,01g

RI (reference Intake) « Referentie-inname van een gemiddelde volwassene (840010 [2000 keal)/Apport de

éférence pour un adutte-type (8400 2/2000 kcal) (AR)/Referenzmenge flr einen durchschnittiichen

rwachsenen (8400 k1/2000 kcal)
""",
        ),
    ),
    LabelFixture(
        barcode = "50184453",
        language = "English",
        perMl = false,
        shows = mapOf(ENERGY to 260.0, FAT to 0.5, SATURATED_FAT to 0.1, CARBS to 30.0, SUGARS to 1.2, PROTEIN to 34.0, SALT to 10.8),
        readRight = 0,
        readWrongly = setOf(PROTEIN),
        texts = listOf(
            """
Nutrition Information

ition: \ntormation 7 dpd
Typical val 009 per per 1009 ee
" pet sold portion” = “ sold pall
. „100kJ kJ Thiamin zel somo
„6okcal 2ikeal (700% NRY) een RV)
Ener) foe <0 Riboflavin el ie
j 4g < O19 EA
Fat _ tes | Niacin 69m '
eef 4 aa Ee, dk NRV) ie
Carbo : ic Aci
of which sug ars 349 hy ae (ask NRY) (50 HRV)
protein _ ${'$'} 10.89 minBi2 24) 1.
salt (050% NRV) (ree NRV)

esofbreal ,
al Coen V2 orto Nun Nutrient Reference Value
ar :
""",
            """
nutrition Information y he iH :
4 Typical vala®® per | perlen
“ pe id portion“ per 100g per
4 rook) „B&K Thiamin a sr
energy = og0kcal 21kcal q 00% WR o.62mg
EE < — * +t Riboflavin 6 amg N) en. RV)
ast og 24 Mich aen Gm
carbohydralé 69m 55ma
1.29 < 0.50 (431
of which sugars 340 270 Folic Acid 1 NRV) (34% NRV)
protein ie | tao toog |
salt 1089 08 Vitamin B12 249, a : RV)
«tq portion = 8g based on 2 slices of bread , (960% NRV) ek NRV)
me contains approx 31 portion Seen Value
""",
        ),
    ),
    LabelFixture(
        barcode = "5059319023533",
        language = "Dutch",
        perMl = false,
        shows = mapOf(ENERGY to 389.0, FAT to 1.2, SATURATED_FAT to 0.4, CARBS to 86.0, SUGARS to 7.9, FIBRE to 2.9, PROTEIN to 7.0, SALT to 1.0),
        readRight = 6,
        readWrongly = setOf(),
        texts = listOf(
            """
974] VALEURS NUTRITIONNELLES

Energie 389 Kcal

1649 KJ
Matières grasses 1.2¢
Dont acides gras saturés 0.4 ¢
Glucides 86 g
Dont sucre 7.9
Fibres alimentaires 2.99
Protéines 73
Sel 1g

Calcium
""",
            """
974] VALEURS NUTRITIONNELLES

Energie 389 Kcal

1649 KJ
Matières grasses 1.2¢
Dont acides gras saturés 0.4 ¢
Glucides 86 g
Dont sucre 7.9
Fibres alimentaires 2.99
Protéines 73
Sel 1g
Calcium
""",
        ),
    ),
    LabelFixture(
        barcode = "5060088707685",
        language = "Dutch",
        perMl = false,
        shows = mapOf(ENERGY to 368.0, FAT to 11.0, SATURATED_FAT to 1.7, CARBS to 56.0, SUGARS to 49.0, FIBRE to 9.5, PROTEIN to 6.6, SALT to 0.02),
        readRight = 7,
        readWrongly = setOf(),
        texts = listOf(
            """
NUtRItIONeLe INFO / VALEURS NUTRITIONNELLES /

NaHRWeRtaNGaBeN / V9zivove UDaie
Per/Pour/ Per/Pour/
Pro/Na100g Pro/Na 35g

Energie/Energie/Energie/ 1547 kd 550 kJ
Energetická hodnota 368 kcal 131 kcal
Vetten/Matières grasses/Fett/Tuky lig 3,99
waarvan verzadigde vetzuren/ Lg ~ 06g
dont acides gras saturés/davon gesattigte

Fettsäuren/z toho nasycené mastné kyseliny

Koolhydraten/Glucides/ 56g 20g
Kohlenhydrate/Sacharidy

waarvan suikers*/dont sucres’/ 49g Ig
davon Zucker’/z toho cukry’

Vezels/Fibres alimentaires/ 9,59 3,39
Ballaststoffe/Vläknina

Eiwitten/Protéines/EiweiB/Bilkoviny 6,69 2,39
Zout/Sel/Salz/Sûl 0,029 0,0lg

‘Bevat van nature aanwezige suikers/‘Contientdessucres
naturellement présents/"Enthält von Natur aus Zucker/"Obsahuje

pfirozené se vyskytujici cukry.
""",
            """
NUTRITIONELE INFO / VaLEURS NUTRITIONNELLES | i
NAHRWERtaNGaBEN | VYZivOVe UDale
Per/Pour/ Per/Pour/
Pro/Na100g Pro/Na 35g
Energie/Energie/Energie/ 1547 kd 550 kJ
Energetická hodnota 368 kcal 131 kcal
Vetten/Matières grasses/Fett/Tuky lig 3,99
waarvan verzadigde vetzuren/ Lg ~ 06g
dont acides gras saturés/davon gesattigte
Fettsäuren/z toho nasycené mastné kyseliny
Koolhydraten/Glucides/ 56g 20g
Kohlenhydrate/Sacharidy
waarvan suikers*/dont sucres’/ 49g Ig
davon Zucker’/z toho cukry’
Vezels/Fibres alimentaires/ 9,59 3,39
Ballaststoffe/Vläknina
Eiwitten/Protéines/EiweiB/Bilkoviny 6,69 2,39
Zout/Sel/Salz/Sûl 0,029 0,0lg
‘Bevat van nature aanwezige suikers/‘Contientdessucres
naturellement présents/"Enthält von Natur aus Zucker/"Obsahuje
pfirozené se vyskytujici cukry.
pisses.
co
3g Ex 4 S
HELM 5 "060088" 707685 OEE
ee
""",
        ),
    ),
    LabelFixture(
        barcode = "5411188112709",
        language = "English",
        perMl = true,
        shows = mapOf(ENERGY to 14.0, FAT to 1.1, SATURATED_FAT to 0.0, CARBS to 0.0, SUGARS to 0.0, FIBRE to 0.3, PROTEIN to 0.5, SALT to 0.15),
        readRight = 7,
        readWrongly = setOf(),
        texts = listOf(
            """
NUTRITION

Typical values

Energy 58 KJ 14 kcal |
Fat llg

of which Saturates =. Og
Carbohydrate Og

of which Sugars | Og
Fibre 0.39
Protein 0.59
Salt 0.15 g
Vitamins:
eD2 0.75 ug*
of 1.8mg* |
eB12 0.38 ug*
Minerals:

e Calcium 120 mg*
elodine 22.5 ug”

*= 15% of the nutrient reference values
**Reference intake of an average adult (8 400 kJ / 2 000 kcal]
""",
            """
Typical values | per 100 mi //
Energy 58 kJ / 14 kcal
Fat Lig
of which Saturates =. Og
Carbohydrate Og
of which Sugars | Og
Fibre 0.39
Protein 0.59
Salt 0.15 g
Vitamins:
eD2 0.75 ug*
of 1.8mg* |
eBĲ2 0.38 ug”
Minerals:
Calcium 120 mg*
| elodine 22.5 ug”
*= 15% of the nutrient reference values
**Reference intake of an average adult (8 400 kJ / 2 000 kcal]
""",
        ),
    ),
    LabelFixture(
        barcode = "5411188116592",
        language = "English",
        perMl = true,
        shows = mapOf(ENERGY to 20.0, FAT to 0.9, SATURATED_FAT to 0.9, CARBS to 2.7, SUGARS to 1.9, FIBRE to 0.1, PROTEIN to 0.1, SALT to 0.13),
        readRight = 5,
        readWrongly = setOf(),
        texts = listOf(
            """
Nutrition
“baba values per 100 ml

KR Ome LB / 20 heal kcal
= emme Te . TTE g
of which Saturates 0.9g
Carbohydrate 2.79
of which Sugars | | 1.9 g

Keren 01g

Protein | _ Og

Salt hea

Vitamins:

eD 0.75 ug*

Minerals:

e Calcium 120 mg*

* = 15% of the nutrient rreference values

| These values are approxi nmate due to the variations
| which occur in natural ing Mredients.
nl

+ Reference intake of an av eerage adult (8 400 k! / 2 000 kcal)
""",
            """
Nutrition |
“baba values per 100 mi
=. Se 85 kJ / 20 kcal
Of which Saturates 0.99
Carbohydrate 279
of which Sugars | | 19g
Fibre 01g
Protein | _ Og
Salt B 0135 g
Vitamins:
an 0.75 ug*
e BĲ2 0.38 ug* |
Minerals: |
e Calcium 120 mg* |
__*=15% of the nutrient rreference values
These values are approxi nmate due to the variations |
which occur in natural ing trredients.
\ eA EET ATTIC
+ Reference intake of an av eerage adult (8 400 k) / 2 000 kcal)
""",
        ),
    ),
    LabelFixture(
        barcode = "5411188124689",
        language = "Dutch",
        perMl = true,
        shows = mapOf(ENERGY to 40.0, FAT to 1.5, SATURATED_FAT to 0.2, CARBS to 5.8, SUGARS to 0.0, FIBRE to 1.2, PROTEIN to 0.2, SALT to 0.11),
        readRight = 5,
        readWrongly = setOf(),
        texts = listOf(
            """
per 100 mi
169 kJ / 40 kcal

Energie. : | |

_ Vetten 159
__waarvan verzadigdg vetzuren 029
Koolhydraten | TN
waarvan suikers En Og
~ Vezels — a 129
Eiwitten 029g
Zout kn Re
“Vitaminen: 23 gaen
e D2 0,75 pg*
e Riboflavine (B2) 0,21 mg* |
e BĲ2 0,38 ug”
Mineralen:
. eni 120 mg”

= 15% van de voed ges aardereferenties
""",
            """
Energie 169 kJ / 40 kcal
waarvan verzadigdd vetzuren 0,2g

Koolhydraten An BRT
waarvan suikers En Og
Eiwitten 029g
Zout be B
e D2 0,75 ug”
e Riboflavine (B2) 0,21 mg* |
e BĲ2 0,38 Hg”
Mineralen:

_e Calcium on 120 mg”

| * — 15% van de voedif\gsw aardereferenties
""",
        ),
    ),
    LabelFixture(
        barcode = "8000500269169",
        language = "Dutch",
        perMl = false,
        shows = mapOf(ENERGY to 510.0, FAT to 26.3, SATURATED_FAT to 13.5, CARBS to 55.9, SUGARS to 42.9, PROTEIN to 11.5, SALT to 0.445),
        readRight = 0,
        readWrongly = setOf(ENERGY),
        texts = listOf(
            """
Nani
vrednosti / Hranijiva vre H
BPEAHOCTM / Vierat ushaimore

Energie / Energija / Energijska vrednost / (kJ/ _ 2135/ 544 / 7

Enepruja / Energji kcal) 510 130

Matières grasses / Vetten / Fett / Masti /

Mastobe / Macru / Yndyrna @ 26,3 6,7 10
dontacides gras saturés / waarvan verzadigde

vetzuren / davon gesättigte Fettsduren / od kojih @) 135 35 18
Zasiene masne kiseline / od tega nasitene mastobe |

/ on Kou 3acurenu Macmm/ nga të cilat té ngopura
Glucides / Koolhydraten / Kohlenhydrate /_

Ugljikohidrati / Ogljikovi hidrati / Ugljeni hidrati/ _ (9) 55,9 14,3 6
Jarnexugparu / Karbohidrate ts

dont sucres / waarvan suikers / davon Zucker

/ od kojih Seéeri / od tega sladkorji / on KOM _(@-. 429 11,0 12
wekepu /nga të cilatshegerna _

(nes ien Ewes /Betaniene/ @ 15 Aad 6

ljakovin noad Cnoroeeat/ Proveine

EE EE IMKE SS en en en mn
""",
            """
vrednost / Hranijiva vrednost / nyt}
Bpegnoctu / Vierat ushqimore 10 hei wedt de
Energie / Energija / Energijska vrednost / (KJ/ 2135/ 5hh | Í 7
Enepruja / Energji kcal) 510 130
Matières grasses / Vetten / Fett / Masti /
Maëëobe / Macru / Yndyrna @ 263 6,7 10
dontacides gras saturés / waarvan verzadigde
vetzuren / davon gesättigte Fettsduren / od kojih @) 135 35 18
zasiéene masne kiseline / od tega nasi¢ene maScobe : :
/ Of] KOM 3acwTeHM MacTM / nga té cilat të ngopura
Glucides / Koolhydraten / Kohlenhydrate /_ |
Ugljikohidrati / Ogljikovi hidrati / Ugljeni hidrati/ _ (9) 55,9 14,3 6
Jarnexunpatu / Karbohidrate
dont sucres / waarvan suikers / davon Zucker
/ od kojih Se¢eri / od tega sladkorji / op Kou ds 49 11,0 12
wekepu/nga tëcilatshegerna An

___Beljakovine / Proteini / Mporenku / Proteiné

cal) / “Referentni unos za proseËnu odraslu osobu (8 400
""",
        ),
    ),
    LabelFixture(
        barcode = "8076809513753",
        language = "English",
        perMl = false,
        shows = mapOf(ENERGY to 492.0, FAT to 47.0, SATURATED_FAT to 5.3, CARBS to 11.0, SUGARS to 5.0, FIBRE to 3.0, PROTEIN to 4.7, SALT to 3.2),
        readRight = 1,
        readWrongly = setOf(SATURATED_FAT, PROTEIN),
        texts = listOf(
            """
Déclaration Nutritionnelle. ee
Voedingswaarden

Energie - Energie-

Vetten |
dont acides gras saturés -
davon gesattigte Fettsauren - |
waarvan verzadigde vetzuren q 5,
Glucides - Kohlenhydrate -
Koolhydraten g lp
dont sucres - davon Zucker-

waarvan suikers q 5
Fibres alimentaires - 7 hi
Ballaststoffe - Vezels gep

—. L

Protéines - Eiweid -Eiwiten 9 :

Sel - Salz - Zout . ak

EREL / SANS GLUIE" 4
api GLUTENVRIJ

ll
""",
            """
Déclaration nutritionnelc. a
Nahrwertdeklaration.
———_——__${'$'} 1M
Energie -Energie- ony |
Matières grasses - Fett - |
Vetten 0 4
dont acides gras saturés -
davon gesattigte Fettsauren - |
waarvan verzadigde vetzuren q 5,
Glucides - Kohlenhydrate -
Koolhydraten g lp
dont sucres - davon Zucker -
wanmsies 15,
Fibres alimentaires - 20 fi
Ballastsofe-Vezels_!
Sel - Salz - Zou , ; i
ene} /SANS GLUTEN
GLUTEN AL IJTENVRI
""",
        ),
    ),
    LabelFixture(
        barcode = "8076809523547",
        language = "English",
        perMl = false,
        shows = mapOf(ENERGY to 329.0, FAT to 29.0, SATURATED_FAT to 3.4, CARBS to 12.0, SUGARS to 7.8, FIBRE to 2.3, PROTEIN to 3.8, SALT to 2.8),
        readRight = 2,
        readWrongly = setOf(CARBS, PROTEIN, SALT),
        texts = listOf(
            """
Déclaration nutritionnelle -
Nährwertdeklaration - Naringsvarde
Voedingswaarde 1004

Energie - Energie - Kd 1360

Energi - Energie kcal 329
Matières grasses - Fett-Fett-Vetten g 29
dont: acides gras saturés -

davon: gesattiqte Fettsauren -

varav; mâttat fett -

waarvan: verzadigde vetzuren g df
Glucides - Kohlenhydrate -
Kolhydrat - Koolhydraten g "0

dont: sucres - davon: Zucker -
vara: sockerarter - waarvan: suikers 9 7!

Fibres alimentaires - Ballaststoffe -
lber - Vezels g 4

PRE
Proléines - EweiB - Protein- Eiwitten 9 3
Sel - Salz- Salt - Zout q 8

SANS GLUTEN / GLUTENFRE!/
GLUTENFRI / GLUTENVRIJ
""",
            """
Déclaration nutritionnelle -

Nahrwertdeklaration - Naringsvarde -

Voedingswaarde 100g

Energie - Energie - Kd 1360

Energi - Energie Kcal 329

Matières grasses - Fett-Fett- Vetten gq 29

dont: acides gras saturés -

davon: gesattigte Fettsauren -

varav: mattat fet -

waarvan: verzadigde vetzuren g df

Glucides - Kohlenhydrate -

Kolhydrat - Koolhydraten g "0

cont: sucres - davon: Zucker -

Flbres alimentaires - Ballaststoffe -

Fiber - Vezels q 49

Pe ee

Proléines - EweiB - Protein - Eiwitten 9 3

See

Sel Salz - Sat - Zout Ee
SANS GLUTEN / GLUTENFRE!/

GLUTENFRI / GLUTENVAM
""",
        ),
    ),
    LabelFixture(
        barcode = "8711521947195",
        language = "Dutch",
        perMl = false,
        shows = mapOf(ENERGY to 352.0, FAT to 1.2, SATURATED_FAT to 0.2, CARBS to 38.2, SUGARS to 8.0, FIBRE to 25.5, PROTEIN to 23.8, SALT to 0.04),
        readRight = 6,
        readWrongly = setOf(),
        texts = listOf(
            """
oedingswaarde per 100 g: energie 1478 kJ /
352 kcal, vetten 1,2 g, waarvan verzadigd
0,29, koolhydraten 38,2 g, waarvan suikers

_8,0g, voedingsvezels 25,5 g, eiwitten 23,8 g,
zout 0,04 g.
""",
            """
oedingswaarde per 100 g: energie 1478 kJ /
352 kcal, vetten 1,2 g, waarvan verzadigd
0,29, koolhydraten 38 2 g, waarvan suikers
_80g, voedingsvezels 25,5 g, eiwitten 23,8 g,
zout 0,04 g.
""",
        ),
    ),
    LabelFixture(
        barcode = "8711521947225",
        language = "Dutch",
        perMl = false,
        shows = mapOf(ENERGY to 333.0, FAT to 0.9, SATURATED_FAT to 0.2, CARBS to 44.9, SUGARS to 2.1, FIBRE to 15.2, PROTEIN to 23.4, SALT to 0.04),
        readRight = 7,
        readWrongly = setOf(),
        texts = listOf(
            """
ygswaarde per 100 g: energie 1395 kJ /
33 kcal, vetten 0,9 g, waarvan verzadigd
0,2 g, koolhydraten 44,9 g, waarvan suikers
2,1 g, voedingsvezels 15,2 g, eiwitten 23,4 g,
zout 0,04 q.

FAA Ah CO
""",
            """
ygswaarde per 100 g: energie 1395 kJ /
33 kcal, vetten 0,9 g, waarvan verzadigd
0,2 g, koolhydraten 44,9 g, waarvan suikers
2,1 g, voedingsvezels 15,2 g, eiwitten 23,4 g,
zout 0,04 q.
""",
        ),
    ),
    LabelFixture(
        barcode = "8713576236217",
        language = "Dutch",
        perMl = false,
        shows = mapOf(ENERGY to 597.0, FAT to 48.5, SATURATED_FAT to 4.9, CARBS to 7.5, SUGARS to 1.5, FIBRE to 4.2, PROTEIN to 30.5, SALT to 0.0),
        readRight = 1,
        readWrongly = setOf(SATURATED_FAT, CARBS, SUGARS, PROTEIN),
        texts = listOf(
            """
Voedingswaarde/Nährwerte/Nutritional
values Naleur nutritive/Valores nutricionales/
Naringsvarde 100 g

Energielenergvlénergielenergia/energi 2418 col 2

velFettifatigraissesigrasas
-waarvan verzadigd/davon gesätfigte Fettsauren/

/ of which saturates/dont acides gras saturés/de las 9
cuales acidos grasos saturados/varav mattat felt
‘oolhydraten/Kohlenhydrate/carbohydrate/ 159
glucides/hidratos de carbono/kolhydrat |

Waarvan suikers/davon Zucker/of which sugars/dont (5
ma be cuales azúcares/varav socket
~<tis/Daliaststoffe/fibre/fibres alimentaires

flbra alimentaria/fiber mn

il

“WiUEWelR/protein/protéines/proteinas == = —
‚Wade —

DN

/
7
""",
            """
Voedingswaarde/Nährwerte/Nutritional
values/Valeur nutritive/Valores nutricionales/
Naringsvarde /100 g |
Energieleneray/éneraie/energia/energi 2474 KIST kcal
velFettfatigraisses/grasas 48.5 9
_Waarvan verzadigd/davon gesattigte Fetfsäuren/
/__ofwhich saturates/dont acides gras saturés/de las
oves acids grasos saturados/varav méttatfet! ASS
Koolhydraten/Kohlenhydrate/carbohydrate!
glucides/hidratos de carbono/kolhydrat 18 §
mechs cuales azúcares/varav sockerarter
was allaststoffe/fibre/fibres alimentaires/
‘7a almentaraliber oe A
„ eMel/protein/pr br 2
, _ WSabisaltsejsal ger 008
""",
        ),
    ),
)
