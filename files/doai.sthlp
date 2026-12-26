{smcl}
{* version 1.1.1   26dec2026}{...}
{viewerjumpto "Quick start" "doai##start"}{...}
{viewerjumpto "Worked examples" "doai##examples"}{...}
{viewerjumpto "Repeated and unknown commands" "doai##commands"}{...}
{viewerjumpto "Loop example" "doai##loop"}{...}
{viewerjumpto "Scan a folder" "doai##scan"}{...}
{viewerjumpto "Accept a finding" "doai##ignore"}{...}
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
{help doai##rules:Rule codes} | {help doai##install:Install} | {help doai##syntax:Syntax} |
{help doai##privacy:AI and privacy} | {help doai##trouble:Help}{p_end}

{marker start}{...}
{title:Quick start}

{pstd}
Type the next command in Stata's {bf:Command} window. It opens
a ten-part tutorial with two deliberate problems in a skipped block.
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
{cmd:br}, {cmd:summ} and {cmd:reg} could be variable names.
If you meant to browse all observations, use {cmd:br} alone.
Now try typing {cmd:gen br = 1} above {cmd:br br}. DoAI recognizes
the new variable and removes that warning. Two {cmd:br} commands on
separate lines are also fine.{p_end}

{pstd}
For {cmd:sumarize}, DoAI suggests {cmd:summarize}. If a name such
as {cmd:zzqnofind} is missing from the index, DoAI underlines each
occurrence in command position. Short names count too. Try
{cmd:which zzqnofind} in the Command window to check whether Stata
can find it. A custom command may be available to Stata even if
DoAI cannot find it. A known community command without a local
match gets a package note in Checks.{p_end}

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
Suppose you are in a project folder. Its {cmd:dofiles} subfolder
contains {cmd:main.do}, several analysis scripts and an {cmd:ado}
folder. Start with a local scan. This reads saved files without
running any code or opening a dataset.{p_end}

{p 8 8 2}{cmd:doai scan using "dofiles"}{p_end}
{p 8 8 2}{cmd:return list}{p_end}

{pstd}
Compare {cmd:r(files)} with the number of scripts you expected.
Investigate {cmd:r(skipped)} before relying on the totals. To get a
row for every finding, name a CSV file. DoAI overwrites an existing
file only when you add {cmd:replace}.{p_end}

{p 8 8 2}{cmd:doai scan using "dofiles", saving("checks.csv")}{p_end}
{p 8 8 2}{cmd:doai scan using "dofiles", saving("checks.csv", replace)}{p_end}

{pstd}
Read the file, line, column, severity, rule, title and detail in
{cmd:checks.csv}. If it points to line 12 of {cmd:main.do}, open
that file and go to line 12. To inspect this file in Results, use{p_end}

{p 8 8 2}{cmd:doai check using "dofiles/main.do"}{p_end}

{pstd}
This example uses a fictitious folder. Substitute your own paths.
Only local checks run. The report can contain private paths and variable
names, so keep it with the project.{p_end}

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
From the Command window, save the practice file and run all of it.
Stata skips the opening puzzle. The tutorial uses {cmd:preserve}
before clearing memory to make twelve fictional listings.
After the calculations, {cmd:restore} brings back your data.
The tutorial saves no datasets and sends no AI requests.{p_end}

{p 8 8 2}{cmd:doai demo, saving("cars.do", replace)}{p_end}
{p 8 8 2}{cmd:do "cars.do"}{p_end}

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
Changing {cmd:pw=share} to {cmd:pw=weight} removes this warning.{p_end}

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
Only enter 0 when you know that no cases had this code.{p_end}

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
DoAI cannot see checks in another file or facts about the data. When
you know that a line is right, say so beside it.{p_end}

{p 8 8 2}{cmd:keep if income > 5000   // doai: ignore MISS (checked in clean.do)}{p_end}

{pstd}
On a line of its own, the comment covers the next command. The second
form below covers the whole file. Without a code, a comment covers
every rule. Text after the codes is for your readers.{p_end}

{p 8 8 2}{cmd:* doai: ignore MISS UNKNOWN}{p_end}
{p 8 8 2}{cmd:* doai: ignore-file UNKNOWN}{p_end}

{pstd}
To leave out a rule for one report, name it in the command.
{cmd:r(ignored)} counts the findings that were left out.{p_end}

{p 8 8 2}{cmd:doai check using "analysis.do", ignore(MISS)}{p_end}
{p 8 8 2}{cmd:doai scan using "dofiles", ignore(UNKNOWN SSC)}{p_end}

{marker install}{...}
{title:Install, update or remove}

{pstd}
{bf:Install from SSC.} Type this command in Stata's Command window.{p_end}

{p 8 8 2}{cmd:ssc install doai}{p_end}

{pstd}
{bf:Install from GitHub.} This gives the current source version. Paste
the command as a single line. See the
{browse "https://github.com/arehman10/doai":project page} for the source
and platform requirements.{p_end}

{p 2 2 0}{cmd:net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")}{p_end}

{pstd}
{bf:Install offline.} If you have the DoAI-net ZIP, extract it first.
Use the full path to the folder containing {cmd:stata.toc},
{cmd:doai.pkg} and the {cmd:files} subfolder. For example,{p_end}

{p 8 8 2}{cmd:net install doai, from("C:/Downloads/DoAI-net")}{p_end}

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
{bf:Update an installed copy.} Save drafts and stop DoAI.
For a copy from SSC, type{p_end}

{p 8 8 2}{cmd:doai stop}{p_end}
{p 8 8 2}{cmd:ssc install doai, replace}{p_end}

{pstd}
{bf:Change from a GitHub copy or a beta to SSC.} Check which package
Stata finds. Remove the earlier registration before installing the
new version. Using {cmd:replace} alone can leave two entries in
{cmd:ado dir}.{p_end}

{p 8 8 2}{cmd:which doai}{p_end}
{p 8 8 2}{cmd:ado dir}{p_end}
{p 8 8 2}{cmd:ado uninstall doai}{p_end}
{p 8 8 2}{cmd:capture program drop doai}{p_end}
{p 8 8 2}{cmd:ssc install doai}{p_end}

{pstd}
If Stata reports multiple matches, run {cmd:ado dir}. Identify the
number of each DoAI entry. For example, {cmd:ado uninstall [3]}
removes package number 3. Use this only if entry 3 actually names
DoAI. Recheck the list before each removal. Reinstall once.{p_end}

{pstd}
For a manual copy in PERSONAL, back up the old DoAI files outside
the ado path first. Keep personal edits and review history.
Then install one copy as shown above and verify that Stata finds
the new version.{p_end}

{p 8 8 2}{cmd:which doai}{p_end}
{p 8 8 2}{cmd:doai status}{p_end}
{p 8 8 2}{cmd:ado dir}{p_end}

{pstd}
To remove an installed copy, close DoAI and type
{cmd:ado uninstall doai}. This leaves review history intact.{p_end}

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
overwritten only with {cmd:replace}. Each finding has a
one-based line and column. Skipped files have a separate row.
Files without findings have no row. With {cmd:doai demo},
{opt saving(filename.do [, replace])} saves the practice file without
opening an editor.{p_end}

{phang}
{opt quick} keeps independent file checks and skips project checks.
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
{bf:Copy} copies a proposed fix. Replace only the relevant code.
Marks are temporary and stay out of the saved file.{p_end}

{pstd}
Local checks use the entire document, even with a selection.
They cover common assignment, comparison, loop and display errors,
missing delimiters, unclosed blocks, misspellings, missing-value risks
and some merge problems. DoAI can flag overlapping recodes, repeated
tests, likely encoding problems, long labels, cleanup order and
calculations with inconsistent units. Saved-file checks also look
for matching helper commands beside the file and under its
{cmd:ado} subfolder.
Structured option tables from installed help
can suggest spellings. These tables can omit valid options.
Use {cmd:help} for the command to verify a warning.{p_end}

{pstd}
A comparison such as {cmd:income > 5000} is flagged unless the code
above it rules out missing values. DoAI understands {cmd:assert},
{cmd:keep if}, {cmd:drop if}, {cmd:isid} and similar lines, and it
forgets them when a later line can bring missing values back.
Commands after a top-level {cmd:exit} never run, so DoAI adds a note
and stops there.{p_end}

{pstd}
A clean report does not establish that code will run. Checks cannot
know observation values, expanded macros, active programs, all legal
options or the effects of called files. Input data and other languages
are skipped. The size limit is 4 MiB. Statements over 80,000 characters
receive a note and are skipped.{p_end}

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
Each finding shows a code. Use it with {cmd:ignore()} or in a
{help doai##ignore:comment}. Codes can be typed in lowercase.{p_end}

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
{synopt:{cmd:REPEAT}}command typed twice{p_end}
{syntab:Names, quotes and options}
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
{syntab:The code runs, but the result may be wrong}
{synopt:{cmd:MISS}}missing passes > or >={p_end}
{synopt:{cmd:OVERWRITE}}missing inputs erase a value{p_end}
{synopt:{cmd:FALLBACK}}missing original blocks a fallback{p_end}
{synopt:{cmd:DUPVAR}}variable generated twice{p_end}
{synopt:{cmd:DUP}}duplicates drop, force{p_end}
{synopt:{cmd:MERGE}}merge m:m{p_end}
{synopt:{cmd:MERGEVAR}}merge indicator already exists{p_end}
{synopt:{cmd:RESHAPE}}reshape without i(){p_end}
{synopt:{cmd:PRESERVE}}preserve twice{p_end}
{synopt:{cmd:VCE}}two variance estimators{p_end}
{synopt:{cmd:OVERLAP}}recodes overlap{p_end}
{synopt:{cmd:DUPTEST}}same test twice{p_end}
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
{syntab:Notes}
{synopt:{cmd:SSC}}known package, not installed{p_end}
{synopt:{cmd:BUNDLED}}also ships with the project{p_end}
{synopt:{cmd:LANG}}embedded block skipped{p_end}
{synopt:{cmd:EXIT}}lines after exit not checked{p_end}
{synopt:{cmd:LIMIT}}size limit reached{p_end}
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
question. DoAI keeps replies to older versions separate from current
line markers. It never executes an answer.{p_end}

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
lines including a final empty editor line. {cmd:r(ignored)} counts
findings left out by a comment or {cmd:ignore()}, for {cmd:check} and
{cmd:scan}. A successful check can have findings. {cmd:check} and {cmd:status} return scalar {cmd:r(running)}
equal to 1 when the selected panel is open and 0 otherwise.{p_end}

{pstd}
{cmd:r(first)} is the first flagged line, or zero if none.
{cmd:r(check_ms)} measures the local scan in milliseconds and
excludes startup, file reading and displaying the report.
Results prints up to 150 findings. The panel can show more.{p_end}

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
These counters are zero when the corresponding option is absent.{p_end}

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
