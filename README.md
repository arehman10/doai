# DoAI for Stata

**Version 1.2.0**

DoAI checks a Stata do-file while you type. It marks likely problems on their lines, suggests a next command and lets you ask a signed-in coding agent for help. You can check a whole folder locally without opening an editor or running the scripts.

The package runs with Stata’s Java runtime, ado and Mata. **No Python installation, API key or AI account is needed for the local features.** DoAI leaves your Stata executable and startup profile alone.

## See it work

[![Play the demo. Stata's Do-file Editor with warnings beside the code, and a review by Claude next to it.](docs/doai-demo.jpg)](https://arehman10.github.io/doai/)

**[Watch the demo](https://arehman10.github.io/doai/)** (1 min 44 s, no sound). It is one take in StataNow 19.5 at recorded speed, with scripted typing and clicks.

- DoAI's local checks mark a misspelled command, a loop header and a comparison while the code is edited. Acting on a missing-value warning then changes a result in the table.
- Claude reviews a second do-file while DoAI scans a whole folder. Codex then reviews the same file. Both see the code only after **Send**.

The film shows version 1.0.0. The picture shows the editor after Claude's review, so some of the labels are Claude's.

## Install the local package offline

To try the local package, use a fresh session with an empty, disposable PLUS directory and a separate profile. Extract the net package. Set the working directory to the extracted folder containing `stata.toc`, `doai.pkg` and `files`. Check `sysdir` and `net query` before installing. Stop if either points to your usual installation. Compare any supplied SHA-256 digests to confirm the exact build.

```stata
net install doai, from("`c(pwd)'")
which doai
doai status
h doai
doai demo
```

The checks, tutorial and editor work locally. During offline testing leave coding agents disconnected. Save edits to a separate copy of each example and keep your usual installation intact.

## Try the practice file

1. Run `doai demo`. The practice code contains two deliberate mistakes in a temporary program. The tutorial drops that program without running it.
2. Choose line 10 in **Checks**. Change `count if expensive = 1` to `count if expensive == 1`.
3. On line 8, decide what missing price means. To leave the flag missing when the price is unknown, use `generate byte expensive = price >= 10000 if !missing(price)`.
4. Put the cursor on the blank line above `count`. Choose **Insert** to accept the next-line suggestion or keep typing. Use Undo to remove an insertion.
5. Run the whole practice file. Stata skips the puzzle, preserves your data, builds 12 car listings and restores your data after section 8. Six of the ten priced cars cost at least 10,000. Try a cutoff of 13,000 in a copy to get three of ten. The ten sections also cover grouped summaries, loops, percentages, special responses, weighted samples, panel layouts and project checks.

You can save the practice file under your own name and run the worked examples. Run the entire file so `preserve` runs before `clear` and `restore` brings your data back.

```stata
doai demo, saving("cars.do")
do "cars.do"
```

For a loop such as `forval x = 1 2 3{`, Stata expects a range with a slash or a step. The checker also recognizes a separate display-style error on the next line. Try this correction.

```stata
forvalues x = 1/3 {
    display as text "y = `x'"
}
```

Use `foreach x in 1 4 8 {` instead when the values form an explicit list. See `h doai##loop` for both examples.

## Did I type that command twice?

Open a blank do-file with DoAI running. Type these examples and look at **Checks** without running the lines.

| What you type | What DoAI marks | What to check |
| --- | --- | --- |
| `br br` | The second `br` in amber | Keep both words if `br` names or abbreviates the intended variable. Use `br` alone only to browse all variables. |
| `gen gen x = 1` | The second `gen` in red | Use `gen x = 1`. The different command `gen gen = 1` creates a variable named `gen` and is valid. |
| `summ summ price` | The second `summ` in amber | Keep a variable name or abbreviation. Use `summarize price` only after confirming `summ` was an extra command word and price alone is intended. |
| `reg reg price mpg` | The second `reg` in amber | Confirm the outcome. Expand a variable abbreviation. If its full name is `reg`, use `regress reg price mpg`. Removing it would make price the outcome. |
| `sumarize price` | The misspelled command | DoAI suggests `summarize`. |
| `zzq` or `zzqnofind` | Each unrecognized command name | Try `program list zzq` for a program in memory and `which zzq` for a file or built-in command. |

The editor gives you a moment to finish the current word. Try adding `gen br = 1` above `br br`. The second word now refers to a variable that DoAI can see, and the warning disappears. Two `br` commands on separate lines are separate statements. The checker does not inspect the dataset in memory or run code. Names found only in the community index get a package note. See `h doai##commands` for the walkthrough.

When a selected field is absent, confirm its current name after any renames. Removing the only field from `summ summ, meanonly` can leave `r(mean)` for the last variable summarized. Spell out the intended field and verify the statistic. For a model, inspect `e(depvar)` and the fitted terms even if `e(N)` is unchanged.

## Accept a finding you have checked

DoAI reads the code above a comparison. `keep if income > 5000` is flagged on its own, because a missing income also passes the test. After `assert !missing(income)` it is not flagged. It is flagged again if a line in between can bring missing values back, such as `replace income = . if income < 0` or a `merge`. For a calculation such as `ln(income) > 8`, DoAI says nothing as soon as the code makes missing values unlikely.

DoAI normally treats a field named `year` in a loaded file as complete. Test that assumption in your data. An explicit missing assignment, a replacement or a change of data may invalidate an earlier check. In Stata, `income == .` finds only the plain missing value. Even `drop if income == . | income == .a` leaves `.b` through `.z`. If your analysis excludes all of these codes, use `!missing(income)` on the relevant branch. Preserve the original values if the reasons matter.

Stata returns a missing value when the divisor in `mod()` is zero, negative or missing. DoAI points to a divisor such as `-3` in `gen group = mod(id,-3)`. With a variable divisor, check its values in the data.

When you know that a line is right for a reason DoAI cannot see, say so beside it. The text after the code is for your readers.

```stata
keep if income > 5000   // doai: ignore MISS (checked in clean.do)
```

| Where you write it | What it covers |
| --- | --- |
| `// doai: ignore MISS` at the end of a line | That command |
| `* doai: ignore MISS UNKNOWN` on its own line | The next command |
| `* doai: ignore-file UNKNOWN` anywhere | The whole file |
| `doai check using "a.do", ignore(MISS)` | This report. `doai scan` has the same option. |

`h doai##rules` lists the codes. Letter case does not matter. A bare directive covers all rules except `IGNORE`. Put reasons in parentheses. If the first code is unknown, the comment has no effect even if more words follow. For example, `// doai: ignore mis checked earlier` triggers an `IGNORE` note. Only the `ignore()` option can hide these notes. `r(ignored)` counts other findings omitted by comments or `ignore()`.

### Where additional checks matter

A clean report cannot establish that your results are correct. Check what reached a calculation, how Stata stored its result and which observations a later command actually used. These are useful cases to test.

- **Identical values or a zero denominator.** A standard deviation or total can be zero even with complete inputs. Positive and negative amounts can cancel. Before assigning a share, confirm which observations belong in the total. An undefined share should not by itself select an observation. Keep any separate eligibility route independent.
- **Only one row is left.** After `keep if id == 7` and `summarize score`, there may be no standard deviation. With `xtset id year`, keeping only the last row per panel (`bysort id (year): keep if _n == _N`) leaves no first differences for `summarize D.wage`.
- **A separate reason for eligibility.** If a group has one member, its standardized score `z` may be missing. Use `(z > 2 & !missing(z)) | _n == 3` if the third row always qualifies. Decide separately whether a row with an unknown score and no other reason to qualify should be 0 or missing.
- **No measured income.** If `summarize income` returns `r(N) == 0`, an immediate `replace income = r(mean) if missing(income)` leaves income missing. The same replacement immediately after `summarize wage` can fill missing income with the mean wage by mistake.
- **Partial removal of missing values.** A cutoff at `.b` can leave `.a` in the analysis. A code seen on one field tells you little about the codes in another. Check imported data and data added with `append` too.
- **An expression too large to evaluate.** A finite input can produce a missing result in `exp()` or a high power. If eligibility depends on the mathematical value, compare the input with a valid equivalent threshold when possible. A guard on the stored result alone can discard genuine highs.
- **A result outside the storage range.** A Stata `byte` holds integers from -127 through 100. Both -150 and 150 become missing when stored as a byte, so both pass `pct > 50`. Guarding the stored field excludes both measured values. Recasting it afterward cannot restore them. Widen and recompute from the original inputs first. With positive bases and an unrounded percentage, use `generate double pct = 100 * delta / base if base > 0 & !missing(base, delta)`. Then guard genuine unknowns and verify the numerator, denominator and IDs. A replacement with `nopromote` can also lose values. Preserve intentional rounding when it matters. For instance, comparing 50.2 with a strict cutoff of 50 differs from comparing the rounded value 50.
- **A count that is undefined after a group operation.** Verify which rows contributed. Even a known count can become missing when copied to a narrower variable. Recalculate from the original observations before checking eligibility.

- **A random draw that leaves an empty group.** With `gen treat = runiform() < .5`, every village can receive the same assignment. Verify actual group counts. DoAI can estimate some empty-group risks from simple expressions, but a note about the random seed addresses a separate question of reproducibility.
- **A merge that keeps the old values.** When both files have `income`, the default merge can keep an existing missing value. Check the source of the retained field, the merge results and the policy for conflicts before using `update`.
- **Decimals in a loop.** ``summarize cons if grade == `t'`` finds no rows for a grade such as 3.1 when `grade` is stored as a float. DoAI warns when the name or the code shows that the variable has decimals, as with `share` or `dose`. A name such as `grade` does not show it. And after a line such as `gen high = dose == 2`, DoAI takes `dose` for whole numbers.
- **A date with a time of day.** Passing milliseconds to `year()` can yield a plausible wrong year or a missing value. For a timestamp from `clock()`, use `year(dofc(start))` and verify a known date. A loaded or imported field may lack visible evidence of its units.
- **An empty list.** ``local n : word count `bad'`` gives 0 when nothing was added to the list, and ``100 / `n'`` is then missing.
- **An empty text as id.** After `sort hhid`, `if hhid == hhid[_n-1]` leaves out the first row, except when its `hhid` is an empty text.
- **Two names for one file.** When `$S` ends with a slash, `"${S}ok"` and `"$S/ok"` are the same file. DoAI takes them for two.
- **Older snapshots in the same Stata session.** DoAI takes `snapshot restore 1` as the first snapshot of the do-file.
- **An unverified year.** Test `assert !missing(year)` on all relevant observations. A test restricted to rows with a recorded year cannot establish completeness.

When the do-file calls a helper, a definition in a neighboring file is only a clue. Check whether the definition ran before the call. In a fresh session, `program list helper` checks memory and `which helper` checks what Stata can locate separately. Never run an unfamiliar file solely to remove a warning.

### Check what a correction changes

Read the explanation before applying an edit to a working copy. In a small panel, scroll down through the explanation to reach **Copy**. Rescan and compare the IDs that qualify, the observations included in a rate and any special codes that explain a missing value. A clean scan cannot tell you which policy the analysis requires.

| Decision | What to check |
| --- | --- |
| Count known positives | After `generate high = x > 5 if !missing(x)`, use `count if high == 1`. A bare `count if high` also counts missing flags. Coding those flags as zero changes the denominator of a mean. |
| Preserve an independent route | In `(s > .2 & !missing(s)) \| priority == 1`, priority still qualifies a row when the share is undefined. Decide what a zero or negative total should mean. Compute shares in double precision if a strict cutoff matters. |
| Use a sample median | Request `summarize x, detail`. Check `r(N)` and save `r(p50)` immediately in a fresh scalar before a command such as `count` replaces the results. Check both the score and the cutoff. Decide what to do if the reference sample has no measured values. |
| Extract a year | Confirm that a numeric date represents elapsed days. For milliseconds produced by `clock()`, use `year(dofc(stamp))`. For an exact eight-digit YYYYMMDD value, check the encoding and try `daily(string(stamp,"%08.0f"), "YMD")`. Converting a rounded value cannot reconstruct its lost digits. |
| Update a running value | Preserve each group's opening balance. Specify the chronological order, resolve ties and restrict a lagged update to `if _n > 1` within each group. If an earlier step erased the opening balance, recompute from the original balances. |
| Use a rank cutoff | Inspect the active sort key, including numeric identifiers. Checking it after ranking retains the original denominator. Filtering before ranking can change decisions for measured rows. Verify completeness separately, for example with `assert !missing(key)`. |

### Ordering and pattern matching

Mixed comparisons follow Stata's precedence rules. For a value at least 5 and below 10, write `x >= 5 & x < 10`. Use `inrange()` when both endpoints belong. In `recode`, ranges include both endpoints. Check shared boundaries and fractional values. Handle any special code before broad cleanup removes it, following the applicable codebook.

Before replacing a known amount, verify every required arithmetic input and both sides of a variable threshold. A newly copied value and its source have the same missing status until something changes. For a fallback, check the destination and alternate source. Match the units of the main value, fallback and cutoff separately from any denominator test.

A saved match indicator does not store each row's captures. Match the current row when extracting a group with `regexs()`, then verify IDs after reordering. After `destring qty, generate(amount)`, `qty` remains a string. Check the conversion and use `amount` for numeric comparisons. Keep identifiers with meaningful leading zeros as strings.

A first observation can depend on the sort order. In `bysort group (score): keep if _n == 1`, two observations can share the minimum. If the choice matters, specify how to break ties. For example, use `isid group score id` to check a proposed key and `bysort group (score id): keep if _n == 1` if the lowest ID should win. Decide how to handle missing scores before sorting.

With `gsort -balance, mfirst`, missing keys come first. If three of twenty keys are missing, a double-precision share `_n/_N > .1` selects the third one. With two missing keys it selects neither. The checker cannot count missing keys in an external dataset from the text alone. When tied rows straddle a cutoff, the selected record can vary. If a particular tie rule is intended, specify a secondary key that identifies the row within each tie.

A Stata `version` directive can change which rows `regexm()` matches. For example, the version 17 byte engine does not support the noncapturing group `(?:red|blue)`. Replacing it with `(red|blue)` changes capture numbering. Verify matching IDs, extracted groups and unmatched values together. In Unicode replacements such as `ustrregexra()`, `$1` inserts the first capture. A backslash followed by `1` can insert a literal digit.

Stata rejects `missing()` inside another `missing()` call, including the abbreviation `mi()`. When a numeric calculation already uses one of them, compute the result in a separate variable and check that result. Alternatively, `(expression) < .` requires a finite result. Check that evaluating the expression again is safe.

### Check the original value too

A graph qualifier affects the sample. In `scatter wage age if age > 18`, a missing age passes the comparison. Check the plotted data and any other series or statistics using the same condition. Use `if age > 18 & age < .` if only recorded ages belong. After `collapse (mean) wage if wage > 0, by(region)`, a region with no positive wage can still have a row with a missing mean.

Consider `gen g = 1 if income < 5000` followed by `replace g = 2 if g == .`. Anyone without an income now has `g == 2`. DoAI warns at `g > 1`. If you mean to leave those people out, test `!missing(income)`. By then, `!missing(g)` cannot distinguish them.

Before `mvencode educ, mv(99)`, keep a copy of `educ` if missing reasons matter or use `generate byte recorded = !missing(educ)`. A test on the filled field alone cannot distinguish an ordinary 99 from a replacement. Do not remove all 99s unless that code is reserved. Correct a flag before its first use. A later `replace` cannot change a count you already ran.

A recode can also put missing and measured values in the same category. A later fill can erase the evidence you need to distinguish them. Suppose `band > 2 | priority == 1` selects a record. If a measurement is required on the first branch only, save the original input before filling it. Check its measurement status on the `band` comparison, leaving `priority == 1` independent. Keep the original rule when the category deliberately includes unknowns. DoAI can flag some direct recode, fill and comparison sequences. It offers no replacement for this decision and can miss abbreviations, changed fields or more complex prior conditions.

After `bysort region (income): gen double p = (_n-1)/(_N-1)`, check both the income and the rank. In a one-person region the denominator is zero, so the rank is missing. In a larger region a missing income can get a high rank. Use `gen hi = p > .9 if !missing(p, income)` to leave both cases out of the flag.

The order left by `bysort` also matters on the next line. After `bysort income: gen freq = _N`, the command `gen p = _n/_N` ranks the whole dataset. Missing incomes come last and can pass `p > .9`. Check `income` as well as `p`. If you meant to rank a different variable, sort by it first.

If a replacement affects only some rows, check the input on those rows. For example, `replace x = min(cost,10) if area == 1` puts 10 in `x` when `cost` is missing in area 1. Other areas can have valid values of `x` even when `cost` is missing. If you later change `area` or `cost`, DoAI may only be able to suggest a check on `x`. To keep unknown costs out of the flag, handle them at the original replacement.

```stata
replace x = cond(missing(cost), ., min(cost,10)) if area == 1
gen hi = x > 5 if !missing(x)
```

Outside area 1, an earlier `recode x (.=0)` turns a plain missing value into zero but leaves codes such as `.a` in place. The check on `x` keeps those codes out of the flag too.

Some similar tests can still pass without a warning.

- **A change since the previous observation.** If a missing input on one row made `capital` zero, the next row can show a spurious increase in `capital-capital[_n-1]`. Checking only the current row can miss it. Check the input before assigning zero. If the change should be unknown whenever either tenure is missing, use `by id: gen dx = capital-capital[_n-1] if !missing(tenure,tenure[_n-1])` after sorting by id and year. Then use `gen up = dx>0 if !missing(dx)`.
- **A separate code for unknown values.** If the categories are 1 and 2 and missing values have code 9, DoAI treats `g > 2` as a request for the unknown group. It warns at `g > 1`, which includes both 2 and 9. Check equality tests such as `third == 3` after nested `cond()` calls yourself.
- **A replacement that looks like an ordinary amount.** After `gen paid = cond(missing(income),50000,income)`, DoAI treats 50000 as an imputed amount. If 50000 means “no answer” in your data, `paid > 40000` can include nonrespondents without a warning. The same ambiguity occurs with small numbers such as 0 or 1. Keep the original variable or an indicator for missing answers.
- **A rank with another condition.** After `sort income` and `gen p = _n/_N`, a missing income can pass `p > .9 | female == 1` even when the second condition is false. Checking `missing(p)` cannot detect a missing sort key. Pay special attention to this in examples using `sysuse`, where an explicit check on the rank can silence a warning. Check the sort key directly.
- **An out-of-range date or number in a file you load.** `year(day)` returns a missing value for a daily date before year 100 or after year 9999. A very large number such as `1e45` can be present in a `double` and lost when copied to a `float`. A check on the input alone can miss these cases. Check the new variable too.
- **A group that never varies.** A column initialized to `.` and never filled can put every observation in the same group. A comparison that is always true can pass without a warning. Check group sizes against the original data.
- **A low replacement.** `max(income,1000) < 2000` and `educ < 6` after `mvencode educ, mv(-9)` can include people with no answer. Comparisons with `<` and `==` have less coverage than upper cutoffs.
- **A cap or a row statistic.** After `gen w = min(income,60000)`, `drop if missing(w)` removes no one. The check at `w > 40000` can then stay silent. The same issue can arise with `egen low = rowmin(income cons)` or `rowmax()` when only one input is present. A cap compared with `r(mean)`, a cap on a date such as `min(visit,td(31dec2018))` and a comparison inside `|` can also escape notice.
- **The position in a sort.** After `sort income`, missing incomes can pass `_n > _N-60` or `n > 500` after `gen n = _n`. DoAI recognizes some shares such as `bysort region (income): gen p = _n/_N` followed by `p > .9`. Check raw ranks, ties, dates and equality tests on rank groups yourself.
- **A transformation spread across commands.** A loop that builds a name from a macro, a partial `in` range, a change to the source variable or several replacements can obscure the original missing value. For example, after `gen g = 2` and `replace g = 1 if income < 5000 & female == 1`, a missing income can leave a woman in group 2. Check the original income even if `g > 1` gets no warning.
- **A calculation inside a comparison.** Even with data typed into an `input` block, DoAI can miss `ln(x) > 2` when a row has no `x`. Check that the result of the calculation is present before comparing it.
- **Text that looks numeric.** A match can cover only part of a field. A line break, a character removed only inside `ustrtrim()`, or more digits than a number can hold can make `real()` return missing. DoAI can recognize some of these when the do-file creates the text. It cannot see text inside a loaded file. The meaning of `\d` and `{2}` in `regexm()` also depends on the Stata version. To match exactly two ASCII digits under both version 17 and version 18 or later, use `^[0-9][0-9]$`. Check matched IDs on the original data before filtering. A later check such as `!missing(real(raw))` can protect a comparison but cannot restore discarded rows.

## Does this line do what you meant?

Some mistakes never stop a do-file. DoAI marks these too. Type an example into a blank do-file and leave it unrun.

| What you type | What happens in Stata | What to write |
| --- | --- | --- |
| `sort year` and then `bysort id: gen change = wage - wage[_n-1]` | The second sort does not keep the years in order within `id`, so the result can change from run to run. | `bysort id (year): gen change = wage - wage[_n-1]` |
| `replace income = income if year == 2020` | Nothing changes. | The value you want in the other years, with its condition. |
| `drop if age < 18` | Observations with a missing age stay. | `drop if age < 18 \| missing(age)` if they should go. |
| `if` and `else` blocks with the same code | The condition has no effect. | Correct the block that was copied. |
| `label var answer YESNO` after `label define YESNO 1 "Yes" 2 "No"` | Stata stores the text YESNO as the description, and tables show 1 and 2. | `label values answer YESNO` |
| `gen x = runiform()` without an earlier `set seed` | Assignments can depend on the state inherited from a caller. | For a standalone run, initialize once at a deliberate boundary. If the driver owns the seed, preserve its sequence. |
| `graph export "fig.eps"` after `color(navy%30)` | The EPS file loses the see-through color. | Export PDF or PNG. |

DoAI can miss existing order or generator state. Verify the ordering key and record which draws precede an assignment. Two explicit `vce()` options can conflict even when a legacy `robust cluster(site)` combination is accepted. Confirm which estimator was used.

After `restore, preserve` or `restore, pres`, the saved copy is still active. Another `preserve` can fail with r(621). Use plain `restore` if you want to restore the observations and release that copy.

See `h doai##silent` for the walkthrough.

## Work with existing files

| Command | What happens |
| --- | --- |
| `doai` | Follows the active editor, including unsaved text, on supported Windows systems. |
| `doai side`, `doai bottom`, `doai float` | Puts the panel to the right, below the code or in a separate window. |
| `doai dock` | Chooses the dock position for the available space. |
| `doai next`, `doai previous` | Moves to a flagged line. |
| `doai check` | Prints local findings in Results. A selection does not restrict the local check. |
| `doai check using "analysis.do"` | Checks the saved copy. |
| `doai using "analysis.do"` | Watches a saved file for changes. |
| `doai, portable` | Opens the separate editor. Use `doai check, portable` to check that draft. |
| `doai agent` | Opens a conversation with the selected coding client. |
| `doai review, provider(claude)` | Prepares an outgoing review for inspection. |
| `doai predict, provider(codex)` | Prepares an AI next-line request. Local suggestions work independently. |
| `doai library`, `doai refresh` | Searches installed help or refreshes the command index. |
| `doai menu` | Adds shortcuts to Stata’s User menu for this session. |
| `doai history`, `doai status` | Opens past requests or reports runtime, index and client information. |
| `doai stop` | Closes panels. An unsaved portable draft stays open until you save or close it. |

In **Conversation**, read the explanation and check the highlighted line in the editor. Each Stata example has its own **Copy** button. It copies the code with indentation, without the heading or explanation. **Suggested code** gives the main example more room. A reply never runs on its own. Review the code before pasting or running it.

To open DoAI when a shared do-file runs, these optional lines let a colleague continue if DoAI is absent.

```stata
capture which doai
if !_rc doai
```

## Check a folder

From a project folder that contains a `dofiles` directory, run

```stata
doai scan using "dofiles", saving("review.csv")
return list
```

The scan checks UTF-8 `.do` and `.ado` files in nested folders, with a 4 MiB limit per file. `r(files)` counts checked scripts and `r(skipped)` reports unreadable or unsupported entries. Omit `saving()` for a summary only. The optional UTF-8 CSV includes the file, line, column, severity, rule, title and detail. Skipped files have a `SKIP` status row without a line or column. Use `saving("review.csv", replace)` only to overwrite an earlier report. Give it a path separate from dictionaries, manifests and listed files. Reports can show private paths and variable names. They may quote values typed in `input` rows. Keep reports with the project.

In the source list and CSV `file` column, DoAI adds one leading apostrophe to paths that look like spreadsheet formulas. This includes paths starting with `=`, `+`, `-` or `@`, even after spaces or apostrophes. `@read.do` appears as `'@read.do` and `'@read.do` as `''@read.do`.

If a detail starts with `Detail - `, omit that heading once when reading a path. Keep any second `Detail - ` and all apostrophes. For example, `Detail - '@read.do` refers to `'@read.do`. Use the original path in commands.

Checks cover common syntax and option mistakes, malformed loops, missing-value comparisons, overlapping recodes, merge indicators, labels and some calculations that mix units or lose information. The editor checks the current document. File checks can consult nearby scripts in parent and adjacent folders for command definitions and evidence of how a script is called. Storing a program body does not run it. Verify that a helper is available when its call runs. Try `h doai##scan` for examples.

Command checks skip input rows and code in other languages. Some checks can use the row values. With a simple literal `set obs` and `input`, checks can resume after the last preallocated row. Do not append an extra `end` after filling all such rows. If the boundary is unclear, check later commands separately. Under `#delimit ;` or `#d ;`, terminate a complete command before a `//` comment. A semicolon in a comment or quoted string does not terminate the command. Use `#d cr` to restore newline delimiters.

The statement limit is 80,000 UTF-16 code units after masking and trimming. DoAI replaces comments with spaces and a quoted string with one marker followed by spaces, then trims leading and trailing whitespace. A trailing literal contributes just the marker. Interior spaces and masked positions followed by more code count. Longer statements receive a `LIMIT` note and are skipped. The following command is still checked.

### Add evidence when you have it

```stata
doai scan using "dofiles", quick
doai scan using "dofiles", dictionary("units.csv")
doai scan using "dofiles", manifest("checksums.csv") root(".") saving("verified.csv")
```

- **Quick** keeps file checks, including local command context. Omit `quick` to add project analysis. For example, normalized weights can shift a median at a halfway tie. Confirm that the same weights and sample remain in use after any change of dataset. For a one-time allocation, check the sum of the shares and whether the allocated amounts add up to the original total. Repeated weighting can be deliberate.
- **Dictionary** adds units, labels and optional unweighted category counts. For example, a reported 15 percent and a fallback of `refund / price` can mix 15 and 0.15 in the same variable. A UTF-8 CSV can start with the example below. Use one row per numeric category. A blank frequency is unknown. Only supply zero for a measured zero. `source` is the input filename. Match the dataset, version and population. You can also use a NADA metadata JSON export with a `variables` array, or a dedicated folder of 1–32 CSV or JSON files. Limits are 12 MB each and 48 MB total. No dictionary is downloaded automatically.
- **Manifest** uses a trusted UTF-8 CSV with `path` and `sha256` columns. Supply a relative file path and 64 hexadecimal characters from the data provider. Choose `root()` as the folder containing those paths. It defaults to the scanned folder or a single script’s parent. DoAI reads listed bytes locally without loading a dataset into Stata. It skips links and rejects absolute paths and parent steps. You can combine `manifest()` and `dictionary()`.
- **Results** include `r(project)` for additional findings, `r(variables)` for distinct dictionary names and `r(hashed)` for completed reads. `r(mismatches)` is a subset of the completed reads. `r(absent)` and `r(unverified)` are separate. Review skipped files and missing metadata before interpreting a clean scan.

```csv
variable,source,unit,label,value,category,frequency
discount,books.dta,percent,Advertised discount,,,
delivery,books.dta,,Delivered,1,Yes,89
delivery,books.dta,,Delivered,2,No,0
```

Check populated categories against the intended mapping and compare numeric codes with the labels used for decoding. Account for any uncovered code under the applicable definition. If you intentionally reverse the coding to express a new concept, give it a distinct field and labels.

## Compatibility and privacy

- **Stata 17 or later** with Java 11 or later. Run `java query` to check the configured runtime. The package uses [Stata’s Java integration](https://www.stata.com/stata17/java-integration/) and a prebuilt JAR. No compilation is required to use it.
- **Native Windows panel** tested with English StataNow/MP 19.5, 64-bit Windows and Stata’s Java 21 runtime. The adapter reads the active Do-file Editor through Windows controls. It reserves space next to the code. With different display scaling between applications, an owned panel occupies the reserved area. This is an add-on outside Stata’s own editor implementation. A different Stata build, language, layout or scaling can affect docking. Use `doai float` or `doai, portable` if needed.
- **Portable editor** tested on Windows. macOS and Linux remain previews pending native testing. The portable editor works on its own draft or a saved file. It cannot follow unsaved edits in Stata’s native editor there. Saved-file checking and folder scanning need no graphical display.
- **Local checks and predictions** run without sending source to an AI provider. The open panel reindexes installed help and commands about every five minutes. It checks for updated public command metadata when the cache is at least a week old. The index is derived from [Gaurav Sood’s CC0 Stata Command Index](https://zenodo.org/records/22809256). A background refresh contacts Zenodo without your code or search terms. It installs no packages. Custom ado paths and unindexed commands can be missed.
- **Optional AI** uses the signed-in [Codex](https://developers.openai.com/codex/noninteractive/) or [Claude Code](https://code.claude.com/docs/en/headless) client. DoAI looks for the local command-line programs, including supported desktop installation locations. It does not read open chats. A chat app alone may lack the required client. Use `codex login status` or `claude auth status` to confirm your subscription sign-in. No direct API integration is required. Choose a model or leave it at the client default. Choose an effort from low to extra high beside it. DoAI starts at low. More effort takes longer and uses more of your plan, so the wait for a reply grows from 3 minutes at low to 50 at extra high. The reply shows the model if reported and the effort requested. Plan limits and provider data policies apply.
- **Review the outgoing prompt.** Selection is the default when text is selected. Otherwise the prompt can include the entire document, including comments and literal values. A full-document follow-up may include the last three exchanges on the same tab, client and model. The limit is 160,000 source characters and 1,200 question characters. Check for private text. The guards for common credentials and inline data are incomplete. DoAI never runs a model answer.
- **Auto review is off initially.** On a native Windows tab, choose New chat, clear the selection, preview with a blank question and confirm Auto. This explicitly authorizes future whole-tab requests after edits. DoAI waits for 12 idle seconds and sends at most once a minute, up to 10 times. Closing Agent, pausing, switching tabs, changing the effort or a failed request stops Auto. Low effort suits Auto best, because an edit made before the reply arrives makes it out of date.
- **History.** The command-line clients offer no per-request API storage field here. DoAI records requests and replies locally in encrypted files. On supported Windows systems it uses Windows data protection. The portable fallback needs an owner-only key for AES-GCM. Use `doai history` to read entries and `doai status` to locate them. Protect the logs and key material. The provider may also keep records.

## Later updates and removal

Before an update, save drafts, stop DoAI and verify the active installation with `which doai` and `ado dir`. Follow the instructions for the package you are installing. Restart Stata, check the active path again and confirm there is one DoAI entry.

To remove a single net-managed installation, save drafts, use `doai stop` and then `ado uninstall doai`. Your local review history stays in place.

## Build and test the source

This section is for maintainers. Run from the repository root with the JDK bundled with Stata. Substitute its full `bin/java` path if required. On a separate JDK pass `--sfi=/path/to/sfi-api.jar`.

Verify first from a clean checkout with the original `files/doai.jar` in place.

```text
java Build.java test bench history verify
```

This runs the offline tests, synthetic timing and encrypted history tests. It compares the new build with the packaged JAR and leaves that JAR unchanged. Byte comparison requires the same JDK, sources and resources. The Windows build uses Stata’s Zulu JDK 21.0.13.1 and targets Java 11. History tests need a file system that permits an owner-only key. Neither command contacts an AI provider.

To **replace** `files/doai.jar` with a new build after the offline tests, use this separate command.

```text
java Build.java test
```

The net package installs four files. The JAR contains the Java bridge, checker, interfaces, agent, public index and practice resource. The Stata command temporarily extracts two launcher classes. The worker uses the same Java runtime, loads the package into memory, releases the installed JAR and communicates over a private pipe. There is no listening port. See `files/doai.sthlp` for all 18 examples.

## Author

Attique Ur Rehman · Economist, The World Bank, Development Economics (DEC), Enterprise Surveys

[Author page](https://sites.google.com/view/attique-ur-rehman) · [Email](mailto:attique@worldbank.org)
