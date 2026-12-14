{smcl}
{viewerjumpto "Quick start" "doai##start"}{...}
{viewerjumpto "Worked examples" "doai##examples"}{...}
{viewerjumpto "Loop example" "doai##loop"}{...}
{viewerjumpto "Installation" "doai##install"}{...}
{viewerjumpto "Syntax" "doai##syntax"}{...}
{viewerjumpto "Description" "doai##description"}{...}
{viewerjumpto "Options" "doai##options"}{...}
{viewerjumpto "Live checks" "doai##checks"}{...}
{viewerjumpto "AI and privacy" "doai##privacy"}{...}
{viewerjumpto "Library" "doai##library"}{...}
{viewerjumpto "Stored results" "doai##results"}{...}
{viewerjumpto "Troubleshooting" "doai##trouble"}{...}
{viewerjumpto "Author" "doai##author"}{...}
{viewerjumpto "Also see" "doai##alsosee"}{...}
{vieweralsosee "doedit" "help doedit"}{...}
{vieweralsosee "net install" "help net"}{...}
{vieweralsosee "which" "help which"}{...}
{title:doai - Check Stata code as you write}

{pstd}
{help doai##examples:Examples} | {help doai##loop:Fix a loop} |
{help doai##install:Install} | {help doai##syntax:Syntax} |
{help doai##privacy:AI and privacy} | {help doai##trouble:Help}{p_end}

{marker start}{...}
{title:Quick start}

{pstd}
Type the next command in Stata's {bf:Command} window. It opens
practice code with two deliberate problems. Leave the code unrun.
Local checks need no AI account.{p_end}

{p 8 8 2}{cmd:doai demo}{p_end}

{pstd}
On Windows, {cmd:doai} follows the active Do-file Editor tab, including
unsaved edits. On Mac and Linux, {cmd:doai} opens a separate DoAI editor.
Paste code there or use {bf:Open} to follow a saved file. To try the
same editor on Windows, type {cmd:doai demo, portable}.{p_end}

{pstd}
Choose {bf:Float} for a side panel or {bf:Dock} to bring it back.
Type {cmd:doai stop} to finish. Use {cmd:doai stop, portable} for a
portable window opened on Windows.{p_end}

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
Click {bf:Line 10} in Checks. The red underline marks a test using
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

{pstd}{bf:5. Check a spelling suggestion against local help}{p_end}

{pstd}
Type {cmd:summarize price, detial} in a draft. With the standard
{helpb summarize} help installed, DoAI suggests {cmd:detail}.
Compare the documented options in {cmd:doai library}. The corrected
line is{p_end}

{p 8 8 2}{cmd:summarize price, detail}{p_end}

{pstd}{bf:6. Ask a model about a small selection}{p_end}

{pstd}
Select the line defining {cmd:expensive} in the practice file.
Choose a signed-in CLI. These commands open previews.{p_end}

{p 8 8 2}{cmd:doai review, provider(claude)}{p_end}

{pstd}
Try the question "What happens when price is missing?" Read the
exact prompt before sending. Choose Cancel to keep it local.
For a prediction, clear the selection, place the cursor on the
blank line and use{p_end}

{p 8 8 2}{cmd:doai predict, provider(codex)}{p_end}

{pstd}{bf:7. Start DoAI from a shared do-file}{p_end}

{pstd}
No changes to a do-file are required. If you want the panel to
open when the command is installed, put these two lines together.
They do not identify the calling file or check it automatically.{p_end}

{p 8 8 2}{cmd:capture which doai}{p_end}
{p 8 8 2}{cmd:if !_rc doai}{p_end}

{marker install}{...}
{title:Install, update or remove}

{pstd}
{bf:Install from GitHub.} For a new installation, paste this
command into Stata's Command window as a single line. See the
{browse "https://github.com/arehman10/doai":public beta} for the source
and platform requirements.{p_end}

{p 2 2 0}{cmd:net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")}{p_end}

{pstd}
{bf:Install offline.} If you have the DoAI-net ZIP, extract it first.
Use the full path to the folder containing {cmd:stata.toc},
{cmd:doai.pkg} and the {cmd:files} subfolder. For example,{p_end}

{p 8 8 2}{cmd:net install doai, from("C:/Downloads/DoAI-net")}{p_end}

{pstd}
{bf:Confirm the installation.} Use either installation method once.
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
Use Stata 17 or later and 64-bit Python 3.10 or later. A window
requires Tk. The portable editor and its saved-file checks use
Stata's Python integration. Verify the executable with
{cmd:python query}. To change it before Python starts, substitute
your own executable in this session-only example.{p_end}

{p 8 8 2}{cmd:python set exec "/usr/local/bin/python3"}{p_end}

{pstd}
On Windows the native panel uses {cmd:pythonw.exe}. It checks the
session override, the Python known to Stata, then a local Codex
runtime. If necessary set the override to an existing file.
The optional Windows portable editor can select that local Python
for this session if Stata has no configured Python.{p_end}

{p 8 8 2}{cmd:global DOAI_PYTHON "C:/Python312/pythonw.exe"}{p_end}

{pstd}
{bf:Update.} Save any drafts and stop DoAI. Repeat the original
{cmd:net install} command with {cmd:replace} at the end, whether
you installed from GitHub or from a folder. Reload the command
after the update. This example uses a folder.{p_end}

{p 8 8 2}{cmd:doai stop}{p_end}
{p 8 8 2}{cmd:net install doai, from("C:/Downloads/DoAI-net") replace}{p_end}
{p 8 8 2}{cmd:capture program drop doai}{p_end}
{p 8 8 2}{cmd:doai}{p_end}

{pstd}
To remove a net-managed copy, close DoAI and type
{cmd:ado uninstall doai}. This leaves review history intact.{p_end}

{marker syntax}{...}
{title:Syntax}

{p 8 12 2}{cmd:doai} [{cmd:watch}] [{cmd:using} {it:filename}]
[{cmd:,} {opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai review} [{cmd:using} {it:filename}]
[{cmd:,} {opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai predict} [{cmd:,} {opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai demo} [{cmd:,} {opt provider(name)} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai check} [{cmd:using} {it:filename}]
[{cmd:,} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai status} [{cmd:using} {it:filename}]
[{cmd:,} {opt portable}]{p_end}

{p 8 12 2}{cmd:doai} {cmd:dock} | {cmd:float} | {cmd:library} |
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
{cmd:doai check} prints findings in Results. {cmd:doai status}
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
{opt portable} selects the separate DoAI editor. It is automatic
on Mac and Linux. On Windows, specify it on each command for that
editor, for example {cmd:doai check, portable}.
{cmd:doai portable} is shorthand for {cmd:doai, portable}.
A portable check of a saved file works without Tk.{p_end}

{phang}
{opt provider(name)} selects {cmd:codex} or {cmd:claude}. A new panel
starts with Codex unless you specify Claude. The default model comes
from the CLI. The Windows native panel also has a model selector.
The review shows the reported model name when available.{p_end}

{marker checks}{...}
{title:Live checks and suggestions}

{pstd}
Red underlines flag likely errors. Amber marks warnings.
Short labels appear where the line has room. The panel lists
findings even when labels do not fit. Click a line number to jump.
{bf:Copy} copies a proposed fix. Replace only the relevant code.
Marks are temporary and stay out of the saved file.{p_end}

{pstd}
Local checks use the entire document, even with a selection.
They cover common assignment, comparison, loop and display errors,
missing delimiters, unclosed blocks, misspellings, missing-value risks
and some merge problems. Structured option tables from installed help
can suggest spellings. These tables can omit valid options.
Use {cmd:help} for the command to verify a warning.{p_end}

{pstd}
A clean report does not establish that code will run. Checks cannot
know observation values, expanded macros, active programs, all legal
options or the effects of called files. Input data and other languages
are skipped. The size limit is 4 MiB. Statements over 80,000 characters
receive a note and are skipped.{p_end}

{pstd}
For a local prediction, pause at the end of a partial command or on a
blank line after a supported command. In the native Windows editor,
right-click a cursor suggestion to dismiss it. Press Esc to close
Stata's completion list. For portable editing, insert from the
{bf:Next} bar. {bf:Pause} suspends checks and hides the marks.{p_end}

{marker privacy}{...}
{title:AI and privacy}

{pstd}
Remote AI starts off. {cmd:doai review} previews the selection or,
if none, the full file. {cmd:doai predict} previews a cursor request.
Check the prompt, including comments and strings. Cancel to keep the
request local. On Windows the native panel also offers {bf:Full tab}
and {bf:Full prompt}.{p_end}

{pstd}
A signed-in Codex or Claude Code command-line client is required for
remote review. A desktop chat app alone may not provide that client.
DoAI checks the subscription sign-in and removes API-key variables
from the child environment. Plan limits and extra charges may apply.
Remove credentials, respondent data, private paths and restricted
content. The filters cannot catch every sensitive field.{p_end}

{pstd}
On the native Windows panel, {bf:Auto AI for this tab} requires separate
confirmation. It sends the full tab after 12 idle seconds and changed
versions at most once per minute, up to 10 requests per activation.
It requires an active tab without a selection. Changing documents or
providers, pausing or an AI error disarms automatic review.
A sent request may count toward usage.{p_end}

{pstd}
A request allows 160,000 source characters and an 800-character
question. Results from obsolete document versions are discarded.
DoAI never runs a suggestion automatically.{p_end}

{pstd}
{cmd:doai history} opens encrypted requests and replies, including
submitted code. {cmd:doai status} shows the directory. Windows uses
the current account's data protection. Mac and Linux require the
optional Python {cmd:cryptography} package for AI. Protect the
{cmd:Keys} folder beside {cmd:Reviews}. Losing the key can make
records unreadable. The CLIs have no per-request store setting.
Provider retention is separate.{p_end}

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
notes, {cmd:r(errors)}, {cmd:r(warnings)} and {cmd:r(lines)} for physical
lines including a final empty editor line. A successful check can have
findings. {cmd:check} and {cmd:status} return scalar {cmd:r(running)}
equal to 1 when the selected panel is open and 0 otherwise.{p_end}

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
No result within 15 seconds produces a timeout.{p_end}

{pstd}
{bf:After an update.} Use {cmd:doai stop}, wait for closure and type
{cmd:doai}. If Stata still has old command syntax in memory, save
your work and reopen Stata at a convenient time.{p_end}

{pstd}
{bf:AI is unavailable.} Use {cmd:doai status} and verify the CLI
sign-in. Local predictions and syntax checks work independently.{p_end}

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
