{smcl}
{* version 1.2.2   02jan2027}{...}
{viewerjumpto "Quick start" "doai##start"}{...}
{viewerjumpto "Worked examples" "doai##examples"}{...}
{viewerjumpto "Repeated and unknown commands" "doai##commands"}{...}
{viewerjumpto "Loop example" "doai##loop"}{...}
{viewerjumpto "Scan a folder" "doai##scan"}{...}
{viewerjumpto "Accept a finding" "doai##ignore"}{...}
{viewerjumpto "Code that runs and may be wrong" "doai##silent"}{...}
{viewerjumpto "Installation" "doai##install"}{...}
{viewerjumpto "Syntax" "doai##syntax"}{...}
{viewerjumpto "Description" "doai##description"}{...}
{viewerjumpto "Options" "doai##options"}{...}
{viewerjumpto "Live checks" "doai##checks"}{...}
{viewerjumpto "Rule codes" "doai##rules"}{...}
{viewerjumpto "AI and privacy" "doai##privacy"}{...}
{viewerjumpto "Library" "doai##library"}{...}
{viewerjumpto "Stored results" "doai##results"}{...}
{viewerjumpto "Troubleshooting" "doai##trouble"}{...}
{viewerjumpto "Author" "doai##author"}{...}
{viewerjumpto "Also see" "doai##alsosee"}{...}
{vieweralsosee "doedit" "help doedit"}{...}
{vieweralsosee "ssc" "help ssc"}{...}
{vieweralsosee "which" "help which"}{...}
{title:doai - Check Stata code as you write}

{pstd}
{help doai##examples:Examples} | {help doai##loop:Fix a loop} |
{help doai##commands:Command names} |
{help doai##scan:Scan a folder} | {help doai##ignore:Accept a finding} |
{help doai##silent:Silent mistakes} |
{help doai##rules:Rule codes} | {help doai##install:Install} | {help doai##syntax:Syntax} |
{help doai##privacy:AI and privacy} | {help doai##trouble:Help}{p_end}

{marker start}{...}
{title:Quick start}

{pstd}
To try an offline package, use a separate Stata environment.
See {help doai##install:Installation} for the steps.{p_end}

{pstd}
Type the next command in Stata's {bf:Command} window. It opens
a ten-part tutorial with two deliberate problems in a temporary program.
Start by editing. To run the worked examples, see example 13 under
{help doai##scan:project checks}. Local checks need no AI account.{p_end}

{p 8 8 2}{cmd:doai demo}{p_end}

{pstd}
On 64-bit Windows with Java 21 or newer, {cmd:doai} follows the
active English Do-file Editor tab, including unsaved edits.
On Mac, Linux and older runtimes, it opens a separate DoAI editor.
Use {bf:Open copy} to edit a draft or paste your code there.
On Windows, try {cmd:doai demo, portable} to see this editor.{p_end}

{pstd}
Use {bf:Move} to choose the right side, bottom or floating window.
Try {cmd:doai next} and {cmd:doai previous} to visit flagged lines.
Use {cmd:doai stop} to close the panels. Save a copy of any edited
draft first.{p_end}

{marker examples}{...}
{title:Worked examples}

{pstd}{bf:1. Fix the two findings in the practice file}{p_end}

{pstd}
With the fresh demo visible, enter these commands one at a time.
The check reads the whole active document without running it.
For the optional portable editor on Windows, substitute
{cmd:doai check, portable} for {cmd:doai check} in these examples.{p_end}

{p 8 8 2}{cmd:doai check}{p_end}
{p 8 8 2}{cmd:return list}{p_end}

{pstd}
Expect {cmd:r(errors) = 1} and {cmd:r(warnings) = 1}.
Choose line 10 in Checks, then click {bf:Go to line 10}. The red underline marks a test using
one equal sign. Replace the complete line with{p_end}

{p 8 8 2}{cmd:count if expensive == 1}{p_end}

{pstd}
Line 8 is amber. Stata counts a missing numeric price as greater
than 10000. To keep the indicator missing when price is missing,
replace line 8 with{p_end}

{p 8 8 2}{cmd:gen byte expensive = price >= 10000 if !missing(price)}{p_end}

{pstd}
Run {cmd:doai check} again. Expect zero findings. If instead a missing
price should count as zero, the alternative below does that.{p_end}

{p 8 8 2}{cmd:gen byte expensive = price >= 10000 & !missing(price)}{p_end}

{pstd}
For an assignment such as {cmd:gen x = 1}, use one equal sign.
For a comparison such as {cmd:count if x == 1}, use two.{p_end}

{pstd}{bf:2. Try a prediction and undo it}{p_end}

{pstd}
In a fresh {cmd:doai demo}, click the blank line above {cmd:count}.
Pause after the indentation. Look for {cmd:tabulate expensive, missing}.
Click {bf:Insert}. Undo with Ctrl+Z or Command+Z on Mac. Nothing is
inserted until you accept the suggestion.{p_end}

{marker loop}{...}
{pstd}{bf:3. Fix two causes of invalid syntax in one loop}{p_end}

{pstd}
Paste these three lines into a blank draft. They deliberately
produce {cmd:r(198)} if run. Check them with {cmd:doai check}.{p_end}

{p 8 8 2}{cmd:forval x = 1 2 3{c -(}}{p_end}
{p 12 12 2}{cmd:di as tex "y = `x'"}{p_end}
{p 8 8 2}{cmd:{c )-}}{p_end}

{pstd}
The first line supplies a list where {helpb forvalues} expects
a range. The second uses {cmd:tex}. The command {helpb display} accepts
{cmd:text} or {cmd:txt}. Fix both lines. This version prints
{cmd:y = 1}, {cmd:y = 2} and {cmd:y = 3}.{p_end}

{p 8 8 2}{cmd:forvalues x = 1/3 {c -(}}{p_end}
{p 12 12 2}{cmd:display as text "y = `x'"}{p_end}
{p 8 8 2}{cmd:{c )-}}{p_end}

{pstd}
For a list, use {helpb foreach}. This example visits 1, 4 and 8
in that order. The character before {cmd:x} in the string is a
backtick. The closing character is a straight apostrophe.{p_end}

{p 8 8 2}{cmd:foreach x in 1 4 8 {c -(}}{p_end}
{p 12 12 2}{cmd:di as txt "y = `x'"}{p_end}
{p 8 8 2}{cmd:{c )-}}{p_end}

{pstd}{bf:4. Check a saved file or follow its changes}{p_end}

{pstd}
Replace {cmd:analysis.do} with the name of an existing UTF-8
do-file. Use the full path if it is outside Stata's working folder.
Quote paths containing spaces.{p_end}

{p 8 8 2}{cmd:doai check using "analysis.do"}{p_end}
{p 8 8 2}{cmd:return list}{p_end}

{pstd}
That reads the saved version once. To follow changes each time
you save, use{p_end}

{p 8 8 2}{cmd:doai watch using "analysis.do"}{p_end}

{pstd}
In the portable editor, a watched file is read-only. Click
{bf:Edit copy} to work on a draft, then {bf:Save copy} and choose a
new filename. Edits in Stata appear in the watcher only after a save.{p_end}

{marker commands}{...}
{pstd}{bf:5. Catch a repeated command or a spelling mistake}{p_end}

{pstd}
Open a blank Do-file Editor tab with DoAI running. Type these
lines and leave them in the editor. You can check them without
running the code or loading any data.{p_end}

{p 8 8 2}{cmd:br br}{p_end}
{p 8 8 2}{cmd:gen gen x = 1}{p_end}
{p 8 8 2}{cmd:summ summ price}{p_end}
{p 8 8 2}{cmd:reg reg price mpg}{p_end}
{p 8 8 2}{cmd:sumarize price}{p_end}
{p 8 8 2}{cmd:zzqnofind price}{p_end}

{pstd}
DoAI marks the second {cmd:gen} in red. Remove it to get
{cmd:gen x = 1}. The other repeated words are amber because
{cmd:br}, {cmd:summ} and {cmd:reg} could name or abbreviate variables.
Keep a field you intended to select. If it is absent, confirm the
right field after any renames and type its full name. Use {cmd:br}
alone only if you meant to browse every variable.
Now try typing {cmd:gen br = 1} above {cmd:br br}. DoAI recognizes
the new variable and removes that warning. Two {cmd:br} commands on
separate lines are also fine.{p_end}

{pstd}
In {cmd:reg reg price mpg}, the second {cmd:reg} can be the outcome.
If that is its full name, write {cmd:regress reg price mpg}.
Deleting it makes {cmd:price} the outcome. Check {cmd:e(depvar)}
and the fitted terms even when the sample size stays the same.
In {cmd:summ summ, meanonly}, deleting the only selected field can
leave {cmd:r(mean)} for the last variable summarized. Spell out the
intended name. Use {cmd:summarize price} for {cmd:summ summ price}
only after confirming that {cmd:price} alone was intended and
{cmd:summ} was an extra command word.{p_end}

{pstd}
For {cmd:sumarize}, DoAI suggests {cmd:summarize}. If a name such
as {cmd:zzqnofind} is missing from the index, DoAI underlines each
occurrence in command position. Short names count too.
Use {cmd:program list zzqnofind} to check for a program in memory.
Use {cmd:which zzqnofind} to check for a file or built-in command.
A known community command without a local match gets a package
note in Checks.{p_end}

{pstd}
The editor briefly waits for you to finish typing a name. Use
{cmd:doai check} for an immediate report. These checks run locally.
DoAI never deletes a repeated word or runs a suggested command.{p_end}

{pstd}
For an option typo, type {cmd:summarize price, detial} in a draft. With the standard
{helpb summarize} help installed, DoAI suggests {cmd:detail}.
Compare the documented options in {cmd:doai library}. The corrected
line is{p_end}

{p 8 8 2}{cmd:summarize price, detail}{p_end}

{pstd}{bf:6. Ask a coding agent about a selection}{p_end}

{pstd}
In the practice file, select only the line defining {cmd:expensive}.
Open the agent with either of these commands.{p_end}

{p 8 8 2}{cmd:doai agent, provider(claude)}{p_end}
{p 8 8 2}{cmd:doai agent, provider(codex)}{p_end}

{pstd}
Ask "What happens when price is missing?" Choose {bf:Preview}.
Read the {bf:Outgoing prompt} tab. Only choose {bf:Send} if the text
can be shared with that provider. Close the window to keep the
preview local. Local checks continue while the answer arrives.{p_end}

{pstd}
In {bf:Conversation}, look for the Stata code block. Choose {bf:Copy}
to copy just that code. The {bf:Suggested code} tab shows the main
suggestion on its own. Check it before pasting it into your do-file.
DoAI never runs a reply.{p_end}

{pstd}
For a harder question, choose {bf:High effort} or {bf:Extra high effort}
beside the model before you choose {bf:Preview}. See
{help doai##effort:Effort}.{p_end}

{pstd}
For a quick review preview, try {cmd:doai review, provider(claude)}.
For a next-line preview, clear the selection and click the blank
line above {cmd:count}, then type{p_end}

{p 8 8 2}{cmd:doai predict, provider(codex)}{p_end}

{pstd}{bf:7. Start DoAI from a shared do-file}{p_end}

{pstd}
No changes to a do-file are required. If you want the panel to
open when the command is installed, put these two lines together.
They do not identify the calling file or check it automatically.{p_end}

{p 8 8 2}{cmd:capture which doai}{p_end}
{p 8 8 2}{cmd:if !_rc doai}{p_end}

{pstd}{bf:8. Visit the findings without scrolling}{p_end}

{pstd}
Open a fresh practice file. Type the commands one at a time.
The cursor moves to the next flagged line and wraps around.
{cmd:previous} moves in reverse. These commands use local checks.{p_end}

{p 8 8 2}{cmd:doai next}{p_end}
{p 8 8 2}{cmd:doai next}{p_end}
{p 8 8 2}{cmd:doai previous}{p_end}

{pstd}{bf:9. Choose a layout in Windows}{p_end}

{p 8 8 2}{cmd:doai side}{p_end}
{p 8 8 2}{cmd:doai bottom}{p_end}
{p 8 8 2}{cmd:doai float}{p_end}
{p 8 8 2}{cmd:doai dock}{p_end}

{pstd}
Side puts checks on the right, bottom puts them below the code,
and float opens a separate window. Dock fits the available space.
Small or split views may require a floating panel.{p_end}

{pstd}{bf:10. Check the package's example without opening a window}{p_end}

{pstd}
These commands save the practice file under a name you choose, even
on a machine without a graphical display. Expect one error, one
warning and line 8 first.{p_end}

{p 8 8 2}{cmd:doai demo, saving("cars.do")}{p_end}
{p 8 8 2}{cmd:doai check using "cars.do"}{p_end}
{p 8 8 2}{cmd:return list}{p_end}

{marker scan}{...}
{pstd}{bf:11. Check a reproducibility package in one pass}{p_end}

{pstd}
This local scan reads saved scripts in {cmd:dofiles} without running
them or opening a dataset. Use your own paths.{p_end}

{p 8 8 2}{cmd:doai scan using "dofiles"}{p_end}
{p 8 8 2}{cmd:return list}{p_end}

{pstd}
Compare {cmd:r(files)} with your count. Review {cmd:r(skipped)}.
Save one CSV row per finding. Overwriting requires {cmd:replace}.{p_end}

{p 8 8 2}{cmd:doai scan using "dofiles", saving("checks.csv")}{p_end}
{p 8 8 2}{cmd:doai scan using "dofiles", saving("checks.csv", replace)}{p_end}

{pstd}
{cmd:checks.csv} lists file, line, column, severity, rule, title and
detail. Keep it private. It can show paths and variable names or
quote values typed in {cmd:input} rows. Check one file in Results with{p_end}

{p 8 8 2}{cmd:doai check using "dofiles/main.do"}{p_end}

{pstd}
The source list and CSV {cmd:file} column add one apostrophe to
formula-like paths. {cmd:@read.do} appears as {cmd:'@read.do} and
{cmd:'@read.do} as {cmd:''@read.do}. Omit one leading
{cmd:"Detail - "} in details. Keep repeated prefixes and apostrophes.{p_end}

{pstd}{bf:12. Investigate a warning without changing the file}{p_end}

{pstd}
In a new tab, type the following three lines. Leave them unrun.{p_end}

{p 8 8 2}{cmd:gen duration = hours + minutes / 60}{p_end}
{p 8 8 2}{cmd:replace duration = minutes if missing(hours)}{p_end}
{p 8 8 2}{cmd:replace cost = price + tax if price >= 0 & tax >= 0}{p_end}

{pstd}
Line 2 mixes minutes with hours. If the intended output is hours
and the missing hours should count as zero, use {cmd:minutes / 60}.
For line 3, a missing price can satisfy the comparison and erase a
known cost. If the inputs must both be observed, add
{cmd:& !missing(price,tax)} to the condition.{p_end}

{pstd}{bf:13. Run the car-listing tutorial safely}{p_end}

{pstd}
From the Command window, save the practice file under a fresh name.
After saving succeeds, run the entire file.
Stata defines the opening puzzle as a temporary program and drops it
without calling it. The tutorial uses {cmd:preserve}
before clearing memory to make twelve fictional listings.
After the calculations, {cmd:restore} brings back your data.
The tutorial saves no datasets and sends no AI requests.{p_end}

{p 8 8 2}{cmd:doai demo, saving("cars_tutorial.do")}{p_end}
{p 8 8 2}{cmd:do "cars_tutorial.do"}{p_end}

{pstd}
Six cars cost at least 10,000. Two prices are unknown, so the share
among the ten priced cars is 60%. The weighted example uses eight
listings after excluding an additional zero and a missing weight.
Change the cutoff to 13000 in a copy and run the whole file again.
Expect three of ten. Do not run {cmd:clear} on its own.{p_end}

{pstd}{bf:14. Trace a calculation across two files}{p_end}

{pstd}
Make a folder called {cmd:scripts}. Save the next two lines in
{cmd:scripts/prepare.do} and the third in {cmd:scripts/report.do}.
Only the text is needed. Leave the scripts unrun.{p_end}

{p 8 8 2}{cmd:bysort shop: egen double base = total(weight)}{p_end}
{p 8 8 2}{cmd:gen double share = weight / base}{p_end}

{p 8 8 2}{cmd:collapse (p50) price [pw=share], by(shop)}{p_end}

{pstd}
From the parent folder, compare the two scans.{p_end}

{p 8 8 2}{cmd:doai scan using "scripts", quick}{p_end}
{p 8 8 2}{cmd:doai scan using "scripts", saving("project.csv")}{p_end}

{pstd}
The second scan connects the files. Look for {cmd:MEDWEIGHT} in
{cmd:project.csv}. Rescaling can move a halfway tie through rounding,
even in double precision. Check the median using the original
{cmd:weight} on the same sample when the factor is constant by shop.
Confirm that the median still uses those weights. A new dataset
can reuse the name for a different quantity. For an allocation,
check that the shares sum to one and that the amounts add back to
the original total. Applying a share twice may be intentional
for a different weighting scheme.{p_end}

{pstd}{bf:15. Supply units and categories}{p_end}

{pstd}
Save the next two lines in {cmd:scripts/cost.do}. The discount
is recorded as 15 for 15 percent.{p_end}

{p 8 8 2}{cmd:gen result = discount}{p_end}
{p 8 8 2}{cmd:replace result = refund / price if missing(result)}{p_end}

{pstd}
Save the next two lines as plain UTF-8 text in {cmd:units.csv}
beside the {cmd:scripts} folder, then run the scan in Stata.{p_end}

{p 8 8 2}{cmd:variable,unit,label}{p_end}
{p 8 8 2}{cmd:discount,percent,Advertised discount}{p_end}

{p 8 8 2}{cmd:doai scan using "scripts", dictionary("units.csv")}{p_end}

{pstd}
Look for {cmd:PCTFALL}. A 15-unit refund on a 100-unit price produces
0.15. To express that result as 15, use the following in the file.{p_end}

{p 8 12 2}{cmd:replace result = 100 * refund / price if missing(result) & price > 0 & !missing(price, refund)}{p_end}

{pstd}
Optional dictionary columns
are {cmd:source} (input filename), {cmd:value} (numeric code),
{cmd:category} (code label) and {cmd:frequency} (unweighted count).
Use one row per category. An empty frequency means unknown.
Only enter 0 when you know that no cases had this code.
Before mapping categories, compare populated codes and attached
labels with the dictionary for this population. Decide where each
omitted code belongs. Give a new concept its own field and labels.{p_end}

{pstd}{bf:16. Verify a manifest from a data provider}{p_end}

{pstd}
Suppose {cmd:checksums.csv} has a {cmd:path} column containing
{cmd:inputs/prices.dta} and a {cmd:sha256} column containing the
provider's 64 hexadecimal characters. Work in the folder containing
{cmd:inputs} and {cmd:scripts}. Run the scan as a single command.{p_end}

{p 8 12 2}{cmd:doai scan using "scripts", manifest("checksums.csv") root(".") saving("verified.csv")}{p_end}
{p 8 8 2}{cmd:return list}{p_end}

{pstd}
A {cmd:HASH} finding points to the manifest row. Compare versions
before changing a file. Check {cmd:r(absent)} separately. A file can
be distributed separately or created only after the scripts run.
You can add {cmd:dictionary("units.csv")} to this command.{p_end}

{pstd}
Check the expected file count too. For example, if 14 listed files
are present, 13 match and 2 others are absent, expect
{cmd:r(hashed) = 14}, {cmd:r(mismatches) = 1} and {cmd:r(absent) = 2}.
The changed file is already part of the 14 reads.{p_end}

{marker ignore}{...}
{pstd}{bf:17. Accept a finding you have checked}{p_end}

{pstd}
DoAI reads the code above a comparison. The third line below gets no
{cmd:MISS} warning, because the first line stops when an income is
missing. Delete the first line and the warning appears.{p_end}

{p 8 8 2}{cmd:assert !missing(income)}{p_end}
{p 8 8 2}{cmd:sort income}{p_end}
{p 8 8 2}{cmd:keep if income > 5000}{p_end}

{pstd}
The warning also returns if a line in between can add missing values,
such as {cmd:replace income = . if income < 0} or a {cmd:merge}.
DoAI may miss checks in other files or values known only at run time.
Verify the data before you ignore this warning.{p_end}

{p 8 8 2}{cmd:keep if income > 5000   // doai: ignore MISS (checked in clean.do)}{p_end}

{pstd}
A comment on its own covers the next command. {cmd:ignore-file}
covers the file. A bare directive covers all rules except {cmd:IGNORE}.
An unknown first code triggers that note and the comment has no
effect, even with a reason. Put reasons in parentheses.{p_end}

{p 8 8 2}{cmd:* doai: ignore MISS UNKNOWN}{p_end}
{p 8 8 2}{cmd:* doai: ignore-file UNKNOWN}{p_end}

{pstd}
For one report, {cmd:ignore(IGNORE)} hides notes about unknown
codes. These notes do not count toward {cmd:r(ignored)}.{p_end}

{p 8 8 2}{cmd:doai check using "analysis.do", ignore(MISS)}{p_end}
{p 8 8 2}{cmd:doai scan using "dofiles", ignore(UNKNOWN SSC)}{p_end}

{marker silent}{...}
{pstd}{bf:18. Find lines that run and may not do what you meant}{p_end}

{pstd}
Type these lines in a blank tab and leave them unrun. Stata would
accept lines 2, 3 and 4. DoAI marks each of them.{p_end}

{p 8 8 2}{cmd:sort year}{p_end}
{p 8 8 2}{cmd:bysort id: gen change = wage - wage[_n-1]}{p_end}
{p 8 8 2}{cmd:replace income = income if year == 2020}{p_end}
{p 8 8 2}{cmd:drop if age < 18}{p_end}

{pstd}
Line 2 sorts the data by {cmd:id}, and Stata does not keep the years in
order within each {cmd:id}. The earlier observation can differ from run
to run. Line 3 changes nothing. Line 4 keeps the observations where age
is missing, because Stata treats missing as larger than any number. If
they should go too, these lines say so.{p_end}

{p 8 8 2}{cmd:bysort id (year): gen change = wage - wage[_n-1]}{p_end}
{p 8 8 2}{cmd:drop if age < 18 | missing(age)}{p_end}

{pstd}
For a cohort restricted to recorded ages, the equivalent selection is
{cmd:keep if age >= 18 & !missing(age)}. Without the missing-value
check, either direction keeps both {cmd:.} and {cmd:.a} through
{cmd:.z}. Compare the retained IDs with your eligibility rule.{p_end}

{marker install}{...}
{title:Install the local package offline}

{pstd}
Extract the net package. Use a fresh session with a separate
profile and an empty, disposable PLUS directory. Check {cmd:sysdir}
and {cmd:net query}. Stop if they point to your usual installation.
Use the path of the folder containing {cmd:stata.toc}, {cmd:doai.pkg}
and the {cmd:files} subfolder. For example,{p_end}

{p 8 8 2}{cmd:net install doai, from("C:/Test/DoAI-net")}{p_end}

{pstd}
{bf:Confirm the installation.} Install only one copy.
These commands show which copy is active and open the practice file.{p_end}

{p 8 8 2}{cmd:which doai}{p_end}
{p 8 8 2}{cmd:h doai}{p_end}
{p 8 8 2}{cmd:doai status}{p_end}
{p 8 8 2}{cmd:doai demo}{p_end}

{pstd}
If Stata's working folder already contains {cmd:stata.toc}, this
command works on all three platforms. It passes the full folder
path to {cmd:net install}.{p_end}

{p 8 8 2}{cmd:net install doai, from("`c(pwd)'")}{p_end}

{pstd}
The command works from any project folder on the same ado path.
A manual copy in PERSONAL may take precedence. Use {cmd:which doai}
before adding a second installation.{p_end}

{pstd}
Use Stata 17 or later with the bundled Java runtime, version 11
or later. Type {cmd:java query} to check it. The package includes
compiled Java, an ado command and Mata checks on returned results.
There is no separate interpreter or build step for users.{p_end}

{pstd}
Native editor integration needs 64-bit Windows with Java 21 or newer.
The Windows test system used English StataNow/MP 19.5.
Mac and Linux use the portable editor and await native testing.
For a local check with no display, use {cmd:doai check using}
and a filename.{p_end}

{pstd}
Compare any supplied SHA-256 digests and check that
{cmd:which doai} shows the intended directory.
Preserve any existing registration and user files.{p_end}

{marker syntax}{...}
{title:Syntax}

{p 8 12 2}{cmd:doai} [{cmd:watch}] [{cmd:using} {it:filename}]
[{cmd:,} {opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai agent} [{cmd:using} {it:filename}]
[{cmd:,} {opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai review} [{cmd:using} {it:filename}]
[{cmd:,} {opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai predict} [{cmd:,} {opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai demo} [{cmd:,} {opt saving(filename.do [, replace])}
{opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai check} [{cmd:using} {it:filename}]
[{cmd:,} {opt ignore(codes)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai scan using} {it:folder_or_file}
[{cmd:,} {opt saving(filename.csv [, replace])} {opt ignore(codes)} {opt quick}
{opt manifest(filename.csv)} {opt root(folder)}
{opt dictionary(path)}]{p_end}

{p 8 12 2}{cmd:doai status} [{cmd:using} {it:filename}]
[{cmd:,} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai} {cmd:dock} | {cmd:side} | {cmd:bottom} | {cmd:float} |
{cmd:next} | {cmd:previous} | {cmd:library} |
{cmd:refresh} | {cmd:history} | {cmd:stop} [{cmd:,} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai menu} | {cmd:doai help}{p_end}

{marker description}{...}
{title:Description}

{pstd}
{cmd:doai} starts or shows the editor panel. {cmd:doai demo} opens
a fresh practice draft. {cmd:doai dock} integrates the panel into
the editor. {cmd:doai float} detaches it. On Windows the native
dock can use the right side or bottom of Stata's editor. The portable
dock sits in DoAI's own window.{p_end}

{pstd}
{cmd:doai check} prints findings in Results. {cmd:doai scan} reads
saved scripts and compares related calculations across files.
It ignores other extensions, symbolic links and version control
folders. Simple calls to scripts in the scan can indicate their
order. It never runs those calls or follows them outside the folder.
{cmd:doai audit} is a synonym for {cmd:doai scan}. {cmd:doai status}
reports the editor state, command counts and available clients.
{cmd:doai stop} requests closure for this Stata session. Save any
unsaved portable draft first. Close History with its window button.{p_end}

{pstd}
{cmd:doai menu} adds shortcuts to Stata's User menu for the current
interactive session. It sets the session global {cmd:DOAI_USER_MENU}
to 1 and leaves {cmd:profile.do} alone. {cmd:doai help} opens this page.{p_end}

{marker options}{...}
{title:Options}

{phang}
{cmd:using} {it:filename} selects a saved UTF-8 {cmd:.do} or {cmd:.ado}
file. Include the extension. A saved-file panel on Windows floats
without jumping to the code or inserting text. For a live check of
the current unsaved draft, omit {cmd:using}.{p_end}

{phang}
{opt ignore(codes)} leaves out the named rules from {cmd:check} or
{cmd:scan}. Separate {help doai##rules:rule codes} with spaces, for
example {cmd:ignore(MISS UNKNOWN)}. To accept a single line, write a
comment in the do-file. See {help doai##ignore:example 17}.{p_end}

{phang}
{opt saving(filename.csv [, replace])} writes a UTF-8 CSV with the findings
from {cmd:scan}. Use an existing parent folder. An existing file is
overwritten only with {cmd:replace}. Give the report its own path,
separate from the manifest, listed files and dictionary inputs.
Each source finding has a one-based line and column.
Skipped files have a separate {cmd:SKIP} row with no line or column.
{cmd:SKIP} is a status and cannot be used with {cmd:ignore()}.
Files without findings have no row. With {cmd:doai demo},
{opt saving(filename.do [, replace])} saves the practice file without
opening an editor.{p_end}

{phang}
{opt quick} keeps file checks and skips the additional project analysis.
File checks can still consult nearby scripts for command definitions
and evidence of how a script is called.
Omit this option when supplying a manifest or dictionary.{p_end}

{phang}
{opt manifest(filename.csv)} compares SHA-256 digests of listed
files locally. Only use trusted manifests. It reads file bytes
without loading the data into Stata. See example 16.{p_end}

{phang}
{opt root(folder)} sets the base folder for relative paths in
{cmd:manifest()}. It defaults to the scanned folder or the parent
of a scanned file. Use {cmd:root(".")} for Stata's working folder.
Absolute paths, parent steps and links are rejected in the list.{p_end}

{phang}
{opt dictionary(path)} adds local metadata from a CSV, a NADA JSON
export with a variables array or a dedicated folder with up to 32
such files. See example 15. Use UTF-8 and keep each file within
12 MB and the combined size within 48 MB. Match the data version
and check the units and population. No data are downloaded.{p_end}

{phang}
{opt portable} selects the separate DoAI editor. It is automatic
on Mac and Linux. On Windows, specify it on each command for that
editor, for example {cmd:doai check, portable}.
{cmd:doai portable} is shorthand for {cmd:doai, portable}.
A saved file can be checked without displaying a window.{p_end}

{phang}
{opt provider(name)} selects {cmd:codex} or {cmd:claude}. A new panel
starts with Codex unless you specify Claude. The default model comes
from the CLI. Choose a specific model from the selector in Agent.
The review shows the reported model name when available.{p_end}

{marker effort}{...}
{phang}
{bf:Effort} is chosen beside the model in Agent. It sets how long the
model may think before it answers. More effort takes longer and uses
more of your plan. A new Agent window starts at low. The reply shows
the effort DoAI asked for, because the clients do not report the one
they used. DoAI stops waiting after the time below. {bf:Cancel} stops
a review earlier.{p_end}

{synoptset 22}{...}
{synopt:{bf:Low effort}}3 minutes, for quick checks and Auto{p_end}
{synopt:{bf:Medium effort}}10 minutes{p_end}
{synopt:{bf:High effort}}20 minutes{p_end}
{synopt:{bf:Extra high effort}}50 minutes, for long or difficult files{p_end}

{marker checks}{...}
{title:Live checks and suggestions}

{pstd}
Red underlines flag likely errors. Amber marks warnings.
Short labels appear where the line has room. The panel lists
findings even when labels do not fit. Double-click a finding to jump.
In a short bottom panel, the explanation sits beside the list.
Scroll through it to read any proposed edit before choosing
{bf:Copy}. Replace only the relevant code.
Marks are temporary and stay out of the saved file.{p_end}

{pstd}
Local checks use the entire document, even with a selection.
They cover common assignment, comparison, loop and display errors,
missing delimiters, unclosed blocks, misspellings, missing-value risks
and some merge problems. DoAI can flag conditions that are always or
never true, blocks that repeat the same code, a local that still holds
text from an earlier loop, a value label stored as a description,
overlapping recodes, repeated tests, likely encoding problems, long
labels, cleanup order and calculations with inconsistent units.
Saved-file checks can consult nearby scripts, including scripts
in parent and adjacent folders. A helper named in a program body
need only be available when that call runs. Defining the outer
program stores the body. Check the actual order of calls, including
any calls before the helper is defined. An open do-file is part
of a project when it lies in the folder where Stata works or in a
folder below it.
After {cmd:cd}, type {cmd:doai} again so that DoAI uses the new folder.
Structured option tables from installed help
can suggest spellings. These tables can omit valid options.
Use {cmd:help} for the command to verify a warning.{p_end}

{pstd}
A comparison such as {cmd:income > 5000} is flagged unless the code
above it rules out missing values. DoAI understands {cmd:assert},
{cmd:keep if}, {cmd:drop if}, {cmd:isid} and similar lines, and it
forgets them when a later line can bring missing values back.
For a calculation such as {cmd:ln(income) > 8}, DoAI says nothing as
soon as the code makes missing values unlikely. Commands after a
top-level {cmd:exit} never run, so DoAI adds a note and stops
there.{p_end}

{pstd}
DoAI normally treats {cmd:year} in a loaded file as complete.
Check that assumption. A test limited to observations with
a recorded year cannot establish completeness for all rows.
{cmd:income == .} matches the plain missing value alone.
{cmd:income != .} can still admit {cmd:.a} through {cmd:.z}.
Dropping both {cmd:.} and {cmd:.a} still leaves {cmd:.b} through
{cmd:.z}. Keep an original copy if the reasons matter.{p_end}

{pstd}
{bf:What counts as a yes?} Suppose a recorded score above five or
a confirmed waiver qualifies someone. In a 0/1 field, use
{cmd:waiver == 1} for confirmation. Stata treats {cmd:waiver} alone
as true even when it is missing. To leave the answer unknown when
the score is missing and there is no confirmed waiver, use{p_end}

{p 8 12 2}{cmd:generate byte eligible = score > 5 | waiver == 1 ///}{p_end}
{p 12 12 2}{cmd:if waiver == 1 | !missing(score)}{p_end}
{p 8 8 2}{cmd:count if eligible == 1}{p_end}

{pstd}
Run the two lines joined by {cmd:///} together in a do-file. A
confirmed waiver still qualifies someone with a missing score.
For a policy that counts other unknown scores as zero, use
{cmd:(score > 5 & !missing(score)) | waiver == 1} as the whole
expression, without an {cmd:if} qualifier. Those zeros enter the
denominator of the mean. Missing flags do not.{p_end}

{pstd}
A stored missing result can hide a valid calculation. A byte holds
integers from -127 through 100. If a percentage may fall outside that
range, widen the calculation and recompute from the original inputs
before guarding against missing values. For a percentage such as
{cmd:100 * change / base}, use {cmd:double} from the start, checking
the denominator and any intended rounding. Recasting a stored
missing value cannot restore a lost percentage. A replacement
with {cmd:nopromote} can lose values too. Check the measured
observations, numerator and denominator against the inputs. After a
fill or recode, check the original input before assigning a flag.
Rescan and compare the affected observations after each edit.{p_end}

{pstd}
After {cmd:generate high = x > 5 if !missing(x)}, use
{cmd:count if high == 1} to count known positives or
{cmd:keep if high == 1} to retain them.
{cmd:count if high} counts missing flags, too. When calculating a
mean, a missing flag leaves that observation out of the denominator.
A zero stays in it.{p_end}

{pstd}
Check the step that produced the value. For a sample median, use
{cmd:summarize x, detail}. Check {cmd:r(N)} and save {cmd:r(p50)}
immediately in a fresh scalar before a command such as {cmd:count}
replaces the results. An empty reference sample supplies no median.
Check both the score and the cutoff before classifying observations.
Decide separately what an unavailable cutoff means.{p_end}

{pstd}
The function {cmd:year()} needs days. A value in milliseconds can
give a plausible but wrong year. For timestamps from {cmd:clock()},
use {cmd:year(dofc(stamp))} and verify a known date.
A number written as YYYYMMDD needs a different conversion.{p_end}

{pstd}
If a running value refers to its previous observation, verify the
initial value and row order within each group. For an opening
balance on the first row, keep that row intact and start the
lagged update at {cmd:if _n > 1} within the ordered group.
A comparison guard cannot recover a starting value that an earlier
replacement erased.{p_end}

{pstd}
{bf:Comparisons and replacements.} In a chain such as
{cmd:5 <= x < 10}, precedence determines which comparison gives
the 0 or 1 used by the other. For a lower bound of 5 inclusive and
an upper bound of 10 exclusive, write {cmd:x >= 5 & x < 10}.
Use {cmd:inrange()} only when both endpoints belong. A
{cmd:recode} range includes both endpoints, so check shared
boundaries and fractional values.{p_end}

{pstd}
If a known amount must survive an incomplete update, check every
required operand and both sides of a variable cutoff. After copying
one field to another, the copy cannot be missing while the original
is known unless something changed. For a fallback, check the
destination and the alternate source. Match the units of the main
value, fallback and cutoff, then check the denominator separately.
Handle special codes according to the codebook before a broader
cleanup erases them.{p_end}

{pstd}
{cmd:destring qty, generate(amount)} keeps {cmd:qty} as a string.
Check that the conversion succeeded, then use {cmd:amount} in both
the comparison and its missing-value check. Adding
{cmd:if !missing(qty)} cannot make {cmd:qty > 10} numeric.
Keep identifiers with meaningful leading zeros as strings.{p_end}

{pstd}
{bf:Check the copy before a merge.} A {cmd:float} stores every
integer from -16777216 through 16777216 exactly. The next integer,
16777217, rounds to 16777216. When copying large numeric identifiers
from a {cmd:double}, use {cmd:generate double new_id = old_id}.
Check {cmd:assert new_id == old_id}. If the original was a unique
key, check {cmd:isid new_id} too. Recasting an already rounded copy
cannot restore digits.{p_end}

{pstd}
{bf:Program state.} Under {cmd:#delimit ;} or {cmd:#d ;}, put the
terminating semicolon before any {cmd://} comment. A semicolon in
quotes or in the comment does not end the command. If the next
line starts with {cmd:drop}, Stata can read that word as part of a
variable list. Check the surviving names, even if Stata reports
success. For an intentional multiline list, use one terminator at
the end of the list. {cmd:#d cr} restores newline delimiters.{p_end}

{pstd}
{cmd:restore, preserve} and {cmd:restore, pres} retain the saved
copy. Another {cmd:preserve} can fail with {cmd:r(621)}. Use plain
{cmd:restore} if you want to restore the data and release the copy.{p_end}

{pstd}
Specify {cmd:vce()} only once. {cmd:regress} accepts
{cmd:robust cluster(id)}. {cmd:tobit} rejects both legacy options,
even separately. {cmd:glm} accepts {cmd:robust} with
{cmd:vce(cluster id)}. Use your cluster ID for {cmd:id}
and check the variance estimator. For random draws, record the
starting state and draw order. A seed in an uncalled program
has no effect. Preserve the driver's sequence. For a standalone
run, set the seed once before the first draw.{p_end}

{pstd}
A rank can be finite when the sort key is missing.
Checking that key after ranking keeps the original denominator.
Removing observations first can change ranks for measured rows.
If the first record must be reproducible, specify a tie rule.
Use {cmd:bysort group (score id): keep if _n == 1} only if
the lowest ID should decide ties and the key is unique.
Verify that assumption with {cmd:isid group score id}.{p_end}

{pstd}
Under {cmd:version 17}, {cmd:regexm()} and {cmd:regexr()} treat
a repetition count in braces as literal text. Check the entire
pattern. For two uppercase ASCII letters followed by two digits,
write {cmd:^[A-Z][A-Z][0-9][0-9]$}. Expanding only the digits can
still leave the intended rows unmatched. Compare matched IDs before
changing the compatibility version for a whole do-file.{p_end}

{pstd}
The version 17 byte engine also lacks support for noncapturing
groups. Changing a group can
change the numbers of later captures. A saved match indicator
does not store each row's captures. Match the current row as
you extract its group and verify the results by identifier.{p_end}

{pstd}
Stata rejects nested {cmd:missing()} calls, including {cmd:mi()}.
If a numeric expression already uses one, calculate its value
once in a separate variable and check that result.
The comparison {cmd:value < .} screens out all numeric missing
codes.{p_end}

{pstd}
A clean report does not establish that code will run. Checks cannot
know all observation values, expanded macros, active programs, legal
options or effects of called files. The limit is 4 MiB per file.
Command checks skip input rows and code in other languages. Some
checks can use the row values. With simple {cmd:set obs} and
{cmd:input}, checks can resume after the last row if the count is
known. Do not add an extra {cmd:end} after filling preallocated
rows. If the boundary is unclear, later commands may be skipped.
Check them separately and verify the row count.{p_end}

{pstd}
{bf:Statement length.} DoAI skips a statement and reports {cmd:LIMIT}
when its analyzed span exceeds 80,000 UTF-16 code units. It masks
comments with spaces and replaces each quoted string with one marker
followed by spaces. It then trims leading and trailing whitespace.
A final quoted string contributes only its marker. Spaces inside
the span still count, including masked text followed by more code.
A character outside the basic multilingual plane uses two units.
The next separate command is still checked.{p_end}

{pstd}
For a local prediction, pause at the end of a partial command or
on a blank line after a supported command. Try {cmd:summ} or
{cmd:sum price, det}. Choose {bf:Insert} in the Next bar. The text
and cursor must still match the preview. The portable editor also
accepts Ctrl+Space or Command+Space, subject to OS shortcuts.
{bf:Pause} suspends checks and hides the marks.{p_end}

{marker rules}{...}
{title:Rule codes}

{pstd}
You can use lowercase codes. Use {cmd:ignore()} for any rule or a
{help doai##ignore:comment} for any rule except {cmd:IGNORE}.
Severity depends on context. For example, {cmd:REPEAT} can be a red
error for an extra command or an amber warning for a possible
variable name or abbreviation.{p_end}

{synoptset 14 tabbed}{...}
{synopthdr:code}
{synoptline}
{syntab:Likely errors, in red}
{synopt:{cmd:ASSIGN}}== where = is needed{p_end}
{synopt:{cmd:EQ}}= where == is needed{p_end}
{synopt:{cmd:EXPR}}no expression after ={p_end}
{synopt:{cmd:IF}}nothing after if{p_end}
{synopt:{cmd:OP}}condition ends in an operator{p_end}
{synopt:{cmd:PAIR}}unmatched ( ) or [ ]{p_end}
{synopt:{cmd:OPEN}}{c -(} with no {c )-}{p_end}
{synopt:{cmd:CLOSE}}{c )-} with no {c -(}{p_end}
{synopt:{cmd:INLINE}}code after {c -(} on the same line{p_end}
{synopt:{cmd:AFTER}}code after {c )-} on the same line{p_end}
{synopt:{cmd:COMMENT}}/* with no */{p_end}
{synopt:{cmd:DSTYLE}}display style after as{p_end}
{synopt:{cmd:LOADOPT}}code joined to the clear option{p_end}
{synopt:{cmd:LOOP}}loop header with no {c -(}{p_end}
{synopt:{cmd:EACH}}foreach without in or of{p_end}
{synopt:{cmd:EACHNAME}}no macro name after of local{p_end}
{synopt:{cmd:EACHTYPE}}list type after of{p_end}
{synopt:{cmd:FORHEADER}}forvalues without name ={p_end}
{synopt:{cmd:FORIN}}forvalues with in or of{p_end}
{synopt:{cmd:FORLIST}}forvalues given a list{p_end}
{synopt:{cmd:FORRANGE}}forvalues range{p_end}
{synopt:{cmd:SUMOPT}}detail with meanonly{p_end}
{synopt:{cmd:USING}}merge without using{p_end}
{synopt:{cmd:LABELWORD}}label name before its subcommand, or label typed twice{p_end}
{synopt:{cmd:COMMA}}number with a comma, as in 10,000{p_end}
{syntab:Names, quotes and options}
{synopt:{cmd:REPEAT}}repeated command or possible variable name or abbreviation{p_end}
{synopt:{cmd:QUOTE}}string open at the end of a line{p_end}
{synopt:{cmd:CONT}}/// with no next line{p_end}
{synopt:{cmd:DELIM}}missing semicolon{p_end}
{synopt:{cmd:END}}program without end{p_end}
{synopt:{cmd:MACRO}}` without '{p_end}
{synopt:{cmd:OPERATOR}}===, => or =<{p_end}
{synopt:{cmd:GEN}}generate without ={p_end}
{synopt:{cmd:TYPO}}probable misspelling{p_end}
{synopt:{cmd:UNKNOWN}}command not found{p_end}
{synopt:{cmd:OPTSPELL}}option spelling{p_end}
{synopt:{cmd:OPTARG}}option without its argument{p_end}
{syntab:The result may be wrong, or Stata stops at this line}
{synopt:{cmd:STORAGE}}storage can round a value or make it missing{p_end}
{synopt:{cmd:DATEUNIT}}daily function given milliseconds{p_end}
{synopt:{cmd:MISS}}missing values can change a result or sample{p_end}
{synopt:{cmd:OVERWRITE}}missing inputs erase a value{p_end}
{synopt:{cmd:FALLBACK}}missing original blocks a fallback{p_end}
{synopt:{cmd:DUPVAR}}variable generated twice{p_end}
{synopt:{cmd:DUP}}duplicates drop, force{p_end}
{synopt:{cmd:MERGE}}merge m:m{p_end}
{synopt:{cmd:MERGEVAR}}merge indicator already exists{p_end}
{synopt:{cmd:RESHAPE}}reshape without i(){p_end}
{synopt:{cmd:PRESERVE}}a preserved copy is still active{p_end}
{synopt:{cmd:VCE}}unsupported or conflicting variance options{p_end}
{synopt:{cmd:OVERLAP}}recodes overlap{p_end}
{synopt:{cmd:DUPTEST}}same test twice{p_end}
{synopt:{cmd:ALWAYS}}condition always true{p_end}
{synopt:{cmd:NEVER}}condition or branch never true{p_end}
{synopt:{cmd:CHAIN}}two comparisons in a row{p_end}
{synopt:{cmd:BARE}}variable tested without a value{p_end}
{synopt:{cmd:SELFREF}}new variable computed from itself{p_end}
{synopt:{cmd:STAR}}comment hides code below it{p_end}
{synopt:{cmd:NOCHANGE}}replace x = x changes nothing{p_end}
{synopt:{cmd:SAMECODE}}if and else run the same code{p_end}
{synopt:{cmd:LABELVAR}}value label stored as a description{p_end}
{synopt:{cmd:ORDER}}order within groups not fixed{p_end}
{synopt:{cmd:LEFTOVER}}local keeps text from an earlier loop{p_end}
{synopt:{cmd:GONE}}variable renamed or dropped above{p_end}
{synopt:{cmd:NEARNAME}}name differs from the line above{p_end}
{synopt:{cmd:ZEROFLAG}}missing category becomes 0{p_end}
{synopt:{cmd:UNITS}}fallback in another unit{p_end}
{synopt:{cmd:SCALE}}ratio beside a percentage{p_end}
{synopt:{cmd:BOUNDARY}}rounding above 100 percent{p_end}
{synopt:{cmd:WHOLE}}strict cutoff drops whole units{p_end}
{synopt:{cmd:WEIGHT0}}zero weight on a missing value{p_end}
{synopt:{cmd:KEYORDER}}key compared before its suffix{p_end}
{synopt:{cmd:CODEORDER}}response code erased by cleanup{p_end}
{synopt:{cmd:USERPATH}}path inside a user profile{p_end}
{synopt:{cmd:ENCODING}}garbled characters{p_end}
{synopt:{cmd:LABEL80}}label over 80 characters{p_end}
{synopt:{cmd:REGEXCAP}}capture can read a different match{p_end}
{synopt:{cmd:REGEXREP}}Unicode replacement uses a backslash before a group number{p_end}
{synopt:{cmd:REGEXVER}}byte regex group, backreference or repetition depends on the compatibility version{p_end}
{synopt:{cmd:IMPORTTYPE}}numeric comparison on a string field{p_end}
{syntab:Notes}
{synopt:{cmd:SSC}}known package, not installed{p_end}
{synopt:{cmd:BUNDLED}}also ships with the project{p_end}
{synopt:{cmd:LANG}}command checks skip input rows or embedded code{p_end}
{synopt:{cmd:TWICE}}variable listed twice{p_end}
{synopt:{cmd:SEED}}random draws can depend on the caller's state{p_end}
{synopt:{cmd:NOEXTEND}}encode can add codes to a label{p_end}
{synopt:{cmd:EPS}}graph loses something in an EPS file{p_end}
{synopt:{cmd:EXIT}}lines after exit not checked{p_end}
{synopt:{cmd:LIMIT}}part of the code not checked{p_end}
{synopt:{cmd:IGNORE}}unknown code in an ignore comment{p_end}
{syntab:Across files and metadata, with doai scan}
{synopt:{cmd:CODEGAP}}category missing from a mapping{p_end}
{synopt:{cmd:CODEMEAN}}categories change meaning{p_end}
{synopt:{cmd:COUNTBASE}}count and estimate weights differ{p_end}
{synopt:{cmd:DOUBLEBASE}}share applied twice{p_end}
{synopt:{cmd:EMPTYAND}}condition no case can meet{p_end}
{synopt:{cmd:MEDWEIGHT}}rescaled weights and medians{p_end}
{synopt:{cmd:PAIRGAP}}break in paired categories{p_end}
{synopt:{cmd:PCTAMOUNT}}units of a percentage product{p_end}
{synopt:{cmd:PCTFALL}}fraction mixed with percentages{p_end}
{synopt:{cmd:SPECIALUSE}}response code used after cleanup{p_end}
{synopt:{cmd:ZEROCASE}}zero has no branch{p_end}
{synopt:{cmd:FLOWLIMIT}}project limit reached{p_end}
{synopt:{cmd:HASH}}checksum differs{p_end}
{synopt:{cmd:HASHREAD}}file not verified{p_end}
{synopt:{cmd:HASHROW}}manifest row not valid{p_end}
{synopt:{cmd:ABSENT}}listed files absent{p_end}
{synoptline}

{marker privacy}{...}
{title:AI and privacy}

{pstd}
The local checker and local predictions do not send source text.
The optional agent uses a signed-in Codex or Claude Code command-line
client on your machine. The ChatGPT desktop installation can supply
Codex. A Claude desktop installation alone may still need Claude Code.
Verify sign-in with {cmd:codex login status} or {cmd:claude auth status}
in a terminal. DoAI checks subscription sign-in before sending. It
does not read desktop chats, request API keys or run model tools.{p_end}

{pstd}
{cmd:doai agent} opens a conversation. {cmd:doai review} and
{cmd:doai predict} open previews. The selection is used when present.
Otherwise the whole document is included. {bf:Include whole file}
overrides a selection. Whole-file follow-ups may include up to
three earlier exchanges on the same tab and client. Select an excerpt
or choose {bf:New chat} to exclude earlier turns.{p_end}

{pstd}
Inspect the prompt before sending. It can include comments, paths,
strings and relevant command hints. Keep confidential information
out of requests. Guards for likely tokens and inline data can miss
sensitive text. The service receives the approved text. Provider
terms, usage limits and charges can apply. Responses can be wrong.
Verify suggestions before editing or running code.{p_end}

{pstd}
On native Windows, automatic review is off initially. To enable it,
choose {bf:New chat}, clear any selection and preview a full tab
with a blank question. Use {bf:Auto off} and confirm to allow future
whole-tab requests without reviewing each prompt. After an edit,
DoAI waits for 12 idle seconds, then sends at most once a minute
and at most 10 times per activation. It needs the focused editor.
Changing tabs, clients or effort, pausing, closing Agent or a request
failure stops automatic review. Low effort suits it best, because an
edit made before the reply arrives makes the reply out of date.
Cancellation may still count toward usage.{p_end}

{pstd}
Each request allows 160,000 source characters and a 1,200-character
question. If the code uses commands that another do-file of the project
defines, the prompt lists their names, so that the reply does not call
them unknown. DoAI keeps replies to older versions separate from current
line markers. It never executes an answer. When a reply holds errors or
warnings, its notes wait behind a {bf:Show} button.{p_end}

{pstd}
{cmd:doai history} opens local encrypted requests and replies, including
submitted code. {cmd:doai status} shows their folder. On supported
Windows systems DoAI uses account data protection. Other systems use
Java encryption and an owner-only key. Protect both {cmd:Keys} and
{cmd:Reviews}. Losing the key may make records unreadable.
The clients have no per-request store option. Provider retention
is separate.{p_end}

{marker library}{...}
{title:Command library}

{pstd}
{cmd:doai library} opens command search. The panel checks installed
BASE, SITE, PERSONAL, PLUS and OLDPLACE folders on startup and every
five minutes while active. Search includes aliases and selected help
syntax. Use {cmd:which} for actual command resolution. Custom directories
and programs defined only in memory can be absent.{p_end}

{pstd}
{cmd:doai refresh} also checks Zenodo for updated public command
metadata. A panel checks when the cached metadata is over seven days
old. The request contains no reviewed code. The catalogue covers SSC,
the Stata Journal, the Stata Technical Bulletin and authors' sites.
A catalogue entry is not proof of installation. The previous copy stays
available when offline. No packages are installed or upgraded.{p_end}

{marker results}{...}
{title:Stored results}

{pstd}
{cmd:check} returns scalars {cmd:r(issues)} for all findings including
{cmd:r(notes)}, {cmd:r(errors)}, {cmd:r(warnings)} and {cmd:r(lines)} for physical
lines including a final empty editor line. For {cmd:check} and {cmd:scan},
{cmd:r(ignored)} counts suppressed findings except {cmd:IGNORE} notes.
A successful check can have findings. {cmd:check} and {cmd:status} return scalar {cmd:r(running)}
equal to 1 when the selected panel is open and 0 otherwise.{p_end}

{pstd}
{cmd:r(first)} is the first flagged line, or zero if none.
{cmd:r(check_ms)} measures the local scan in milliseconds and
excludes startup, file reading and displaying the report.
Results prints up to 150 findings. It includes qualifications for
edits that can change the analysis. For a long explanation or edit,
open Checks. For a saved file, the scan CSV includes the full detail.
The panel can show more than 150 findings.{p_end}

{pstd}
{cmd:scan} returns {cmd:r(files)} and {cmd:r(skipped)}, and totals for
{cmd:r(lines)}, {cmd:r(issues)}, {cmd:r(errors)}, {cmd:r(warnings)} and
{cmd:r(notes)}. Here {cmd:r(check_ms)} includes reading files and
writing the optional CSV. The summary lists up to 70 entries.
Use {help doai##scan:saving()} for the complete report.{p_end}

{pstd}
{cmd:r(project)} counts additional project and metadata findings,
already included in the totals. Results shows up to 25 of them.
{cmd:r(variables)} counts distinct dictionary variable names.
{cmd:r(hashed)} counts successful file reads. {cmd:r(mismatches)}
is the subset that differed. {cmd:r(absent)} counts missing files.
{cmd:r(unverified)} counts invalid, duplicate or unreadable entries.
The dictionary count is zero without {cmd:dictionary()}. The file
verification counts are zero without {cmd:manifest()}. A full scan
can report project findings even without either option.{p_end}

{pstd}
A warning is a reason to investigate. Related variable names can
refer to unrelated quantities. Narrow the folder to one workflow
and verify the order, samples and actual data. Dynamic macros,
branches and custom programs can change the result. A clean report
cannot establish that every calculation is correct.{p_end}

{marker trouble}{...}
{title:Troubleshooting}

{pstd}
{bf:Command not found.} Type {cmd:which doai}. Check the folder
containing {cmd:stata.toc} and repeat {help doai##install:installation}
if needed. An archived ZIP is not a net site.{p_end}

{pstd}
{bf:No editor or a stale copy.} The native panel was tested on
English StataNow/MP 19.5 for Windows. A small, split or incompatible
view may require Float. For an independent editor use
{cmd:doai, portable}. To read an existing saved file directly, try
{cmd:doai check using "analysis.do"}. Replace the sample path.
If Stata is busy, finish the current operation and try again.{p_end}

{pstd}
{bf:After an update.} Use {cmd:doai stop}, wait for closure and type
{cmd:doai}. If Stata still has old command syntax in memory, save
your work and reopen Stata at a convenient time.{p_end}

{pstd}
{bf:AI is unavailable.} Use {cmd:doai status} and verify the client
sign-in. Local predictions and syntax checks work independently.{p_end}

{pstd}
{bf:More project warnings than expected.} Run the same scan with
{cmd:quick} and no metadata. If the extra warnings come from
unrelated projects with overlapping names, scan each separately.
If a dictionary count looks wrong, check the input filename and
whether the source variable was recoded earlier.{p_end}

{marker author}{...}
{title:Author}

{pstd}
{bf:Attique Ur Rehman}, Economist{break}
The World Bank {hline 1} Development Economics (DEC), Enterprise Surveys{break}
Email: {browse "mailto:attique@worldbank.org":attique@worldbank.org}{break}
Web: {browse "https://sites.google.com/view/attique-ur-rehman":https://sites.google.com/view/attique-ur-rehman}{p_end}

{marker alsosee}{...}
{title:Also see}

{pstd}
Related commands include {helpb doedit}, {helpb which}, {helpb findit},
{helpb ssc} and {helpb adopath}.{p_end}

{pstd}
Author's SSC commands include {helpb suso} and {helpb survEye}.{p_end}
