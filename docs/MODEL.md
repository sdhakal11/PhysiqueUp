# Muscle EXP and condition model (v2)

Exact scoring rules for the app. Constants live in `data/model-constants.json`, strength standards in `data/strength-standards.json`, colors in `data/color-table.json`. A reference version is in `model/muscle_model.py`, and a tested Kotlin version is in `model/kotlin/MuscleModel.kt`. Check any port against `data/model-test-vectors.json` (tolerance 0.0001).

## The two numbers per muscle
- **EXP**: whole number, starts at 0. Workouts only ever add to it. It drops only if a logged set is edited or deleted.
- **Condition** (0 to 100): drives the color. It is an estimate of how far the muscle is toward a natural lifter's potential, based only on logs. **Peak** is the highest condition reached and is stored in the result.

Recompute everything from the log whenever a workout, bodyweight or profile changes. Never store condition as the only copy. A few years of logs replay almost instantly.

## Inputs
- Profile: `sex` (male, female, unspecified), `heightCm`, dated bodyweights in kg, `startDate`, optional `seed`.
- Set: kg and reps. Convert pounds to kg first (x 0.45359237). Keep the unrounded value.
- Exercise row from `data/exercises-*.json`: `id`, `equipment`, `loadType`, `bodyweightFraction`, `muscles`.
- Bodyweight for a day = the latest entry on or before that day, or the earliest entry if there is none.
- `clamp(x, lo, hi)` limits x to that range. Rounding is always half up: `floor(x + 0.5 + 1e-9)`; the tiny extra stops languages disagreeing on exact halves.
- For `sex = unspecified`, use the average of the male and female results for `refHeightCm` and for `standardLoad`.

## Step 1. Score each set
**Load**
- `loadType = bodyweight_plus`: `load = max(0, weight + bodyweightFraction x bodyweight)`.
- Other types: `load = weight`. If weight is 0, `load = bodyweightFraction x bodyweight`, and those sets keep a separate history under `id#bw`.
- Assisted lifts (`assistedExercises`): treat the entered help as negative, whatever its sign.
- `per_hand` and `per_side`: use the number as typed. Drop sets where load or reps is 0 or less.

**Estimated one-rep max**
```
pctOfMax(reps) = 1                                    if reps <= 1
               = 1 / (1 + reps/30)                    if reps <= 20      (Epley)
               = max(0.30, 0.60 - 0.02 x (reps - 20)) above 20
e1rm = load / pctOfMax(reps)
bestE1rm = load / pctOfMax(min(reps, 20))
```
**Reference** for an exercise = the highest `bestE1rm` among today's sets and earlier days within 84 days (today minus day <= 84). After a long break the old best drops out, so sets are judged fairly again.

**Effort** (0 to 1), with `q = min(1, e1rm / reference)`:
```
q >= 0.6        effort = 1 - 2 x (1 - q)
0.3 < q < 0.6   effort = 0.2 x (q - 0.3) / 0.3
q <= 0.3        effort = 0
```
Warm-ups discount themselves, so no warm-up button is needed.

**Timed exercises** (`timedExercises`: plank, side plank, dead hang, farmer carry): the second number is **seconds**, not reps. Best = highest `load x seconds`, with the same 84-day rule. `share = load x seconds / reference`. Effort is 0 if share < 0.3, otherwise `min(1, share) x min(1, seconds / 20)`.

**Strength factor** (one per exercise per day, the bodyweight comparison):
```
standardLoad(level) = (ratio[level] + extra) x refBW x (bodyweight / refBW) ^ 0.67
   refBW = 80 male, 60 female; extra = bodyweightFraction for bodyweight_plus, else 0
strengthFactor = clamp((reference / standardLoad(intermediate)) ^ p, 0.50, 1.20)
   p = 0.15 for machine and cable, 0.25 otherwise
```
Use 1 when the exercise has no standard, is timed, or is an `#bw` set.

## Step 2. Sets and EXP per muscle per day
Merge every workout on the same local date into one day. For each muscle:
```
raw      = sum over sets of credit x effort
weighted = sum over sets of credit x effort x strengthFactor
capped   = raw if raw <= 11, else 11 + 0.25 x (raw - 11)
sets     = capped x weighted / raw            (0 if raw = 0)
EXP gain = round(10 x (sets + bonus))
bonus    = sum over exercises with a new record of credit x strengthFactor x 0.25
```
A record means today's best beats every earlier day ever logged for that exercise (all time, not 84 days). The first time doing an exercise is not a record.

## Step 3. Condition, one day at a time
Walk every calendar day from the start (`startDate`, or the first workout if that is earlier) to today. On each day, for each muscle, grow first, then fade.

**Grow** (only if `sets > 0`)
```
weekSets = sets in the last 7 days, today included (today minus day < 7)
dose     = (sets / weekSets) x sqrt(weekSets / 10)
H        = clamp((refHeight / heightCm)^2, 0.85, 1.25)     refHeight = 175 male, 162 female
gain     = 2.25 x H x dose x (1 - condition/100)^2
```
If condition is below peak, multiply gain by 1.5. If that would pass the peak, divide the part above the peak by 1.5 again. Limit to 100, then update peak.

**Fade**
```
cover = sets in the last 14 days, today included (today minus day < 14)
floor = 0.15 x peak
short = 1 - min(1, cover / 2)
condition = floor + (condition - floor) x 2^(-short / 35)      only if condition > floor
```
Two hard sets within 14 days hold a muscle steady, so one skipped week costs nothing. A muscle with fewer than 2 credited sets in that window fades slightly. With a seed, add 2 to `cover` for the first 14 days walked so the starting level holds while logging begins.

## Check input before scoring
- Require height 100 to 250 cm, bodyweight 30 to 300 kg and at least one bodyweight entry.
- If a set's `bestE1rm` is over 1.5 times the all-time best for that exercise (after 2 or more days logged), or over 1.5 times the elite standard, ask "Is this right?" before saving. One typo such as 1000 kg would otherwise make normal sets look easy for 84 days.
- Ignore workouts dated after today. A 0 kg set on an exercise with `bodyweightFraction` 0 earns nothing, so ask for a weight.
- Effort is judged against the person's own best, so someone who only ever logs trivial weights still gains condition, though more slowly. The strength factor limits this but does not remove it.
- On bodyweight exercises, gaining bodyweight can count as a record, because more is being lifted.

## Starting level (for someone who already trains)
Ask for months of training and usual sessions per week for each body part. Optionally ask for best lifts.
```
weeks = months x 52 / 12
rate  = 0.0225 x H x sqrt(sessionsPerWeek x 6 / 10)
seed  = min(85, 100 x (1 - 1 / (1 + rate x weeks x 0.75)))
```
0.75 allows for missed weeks. For each best lift with a standard, turn its `bestE1rm` into a score: straight lines between beginner 5, novice 20, intermediate 50, advanced 80 and elite 95; proportional below beginner; 95 at most. Average those scores for each muscle with credit 0.7 or more, then take the midpoint with the experience seed (limit 85). Peak starts equal to the seed. EXP still starts at 0.

`seed` JSON: `{"months":18,"sessionsPerWeek":{"legs":1,"back":1},"bestLifts":[{"exercise":"barbell_back_squat","weight":100,"reps":5}]}`. A missing body part means 0 sessions.

## Last workout summary (test vector field `lastDay`)
The latest workout day up to today: sets and EXP for each muscle that got any, per-exercise detail in first-logged order, and `conditionChange` = condition at the end of that day minus the end of the day before.

## Totals and levels
- Group EXP = sum of its muscles. Total EXP = sum of all groups.
- Group condition = weighted average using `muscles[id].weight` (weights add to 1 per group).
- Level L begins at `50 x n x L x (L - 1)` EXP, where n is how many muscles are in the total (1 for a muscle, 7 for legs, 23 overall). Next level needs `100 x n x L` more. Muscle levels start at 0, 100, 300, 600, 1000 EXP.

## Color
Look up `data/color-table.json` (one hex per whole score) and blend neighbouring entries in plain RGB for decimals. Do not round the score first, or the first workout may not show.

| Score | 0 | 20 | 40 | 60 | 80 | 100 |
|---|---|---|---|---|---|---|
| Hex | #4B4F68 | #4670B8 | #22A5CC | #3CCB9B | #FFC93C | #FFF0B3 |

It gets lighter as the score rises, so progress still reads with color blindness. The table was blended in OKLab.

## What it does in practice
A 170 cm, 70 kg man doing 4 squats, 4 leg curls and 4 leg extensions, adding about 1% a week:

| When | Quads | Hamstrings | Glutes | Quads color | Quads EXP |
|---|---|---|---|---|---|
| First workout | 2.1 | 1.5 | 1.5 | #4B5270 | 75 |
| 10 weeks | 17.4 | 12.9 | 12.9 | #486CAE | 788 |
| 6 months | 35.5 | 27.9 | 28.0 | #3099C8 | 2084 |
| 1 year | 52.6 | 43.8 | 44.0 | #31BDAF | 4209 |
| 2 years | 69.0 | 61.0 | 61.3 | #AACD7B | 8369 |
| 10 weeks, then 1 skipped | 17.4 | 12.9 | 12.9 | #486CAE | 788 |
| 10 weeks, then 10 off | 6.9 | 5.1 | 5.1 | #4B5B82 | 788 |
| Then 5 weeks back | 18.3 | 13.7 | 13.7 | #476DB1 | 1155 |

## Evidence or choice
| Rule | Basis |
|---|---|
| Helper muscles about 0.5, square-root payoff for weekly sets | Evidence: [Pelland, preprint](https://sportrxiv.org/index.php/server/preprint/view/460) |
| Full credit to 11 sets a session | Soft evidence: [Remmert, preprint](https://sportrxiv.org/index.php/server/preprint/download/537/1148/1071). The 25% beyond it is a choice |
| No bonus for splitting the same weekly sets over more days, in steady training | Evidence: [Schoenfeld 2019](https://www.pubmed.gov/30558493/) |
| Sets nearer failure count more | Direction is evidence: [Robinson, preprint](https://sportrxiv.org/index.php/server/preprint/download/295/699/654). The slope is a choice |
| Light sets work if taken near failure, poorly if not | Evidence: [Lasevicius 2019](https://pubmed.ncbi.nlm.nih.gov/31895290/) |
| Fast early gains that slow down | Direction is evidence: [24-week bench study](https://paulogentil.com/pdf/Comparison%20of%20muscle%20hypertrophy%20following%206-month%20of%20continuous%20and%20periodic%20strength%20training.pdf). **The size of 2.25 and "a third at 6 months" are choices**; no muscle-size study found followed people past 24 weeks |
| Nothing lost in the first 1 to 2 weeks | Evidence: [Coleman 2024](https://pmc.ncbi.nlm.nih.gov/articles/PMC10809978/), [Hwang 2017](https://www.pubmed.gov/28328712/) |
| 35-day half-life after that | Fitted: 10 weeks off keeps about 40% here. A [10-week break study](https://pmc.ncbi.nlm.nih.gov/articles/PMC12659766/) works out to about 24% of the gain kept in quads and 47% in biceps |
| Regain 1.5x faster | Compromise. [Halonen 2024](https://pubmed.ncbi.nlm.nih.gov/39364857/) regained 10 weeks of loss in 5. Other studies found no speed-up |
| 15% floor, 2 sets to hold | Choices. Studies suggest 3 to 4 sets a week for holding size and little lasting floor |
| Bodyweight power 0.67 | Evidence: [Jaric 2002](https://rd.springer.com/article/10.2165/00007256-200232100-00002). How much it moves the score is a choice |
| Strength standards | [StrengthLevel](https://strengthlevel.com/strength-standards) app users, not the public. Single-arm pushdown is half the two-arm figure (inferred) |
| Height squared | Lean mass scales close to height squared: [DXA study](https://pmc.ncbi.nlm.nih.gov/articles/PMC6634976). Assumes equal kg gained at any height, which is generous to shorter people. Included because the app is meant to show frame fill |
| EXP, levels, record bonus, group weights, colors | Choices |

Color is a training estimate, not a body measurement. People vary widely on the same program.
