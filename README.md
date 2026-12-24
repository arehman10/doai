# DoAI for Stata

**Version 1.1.0**

DoAI checks a Stata do-file while you type. It marks likely problems on their lines, suggests a next command and lets you ask a signed-in coding agent for help. You can check a whole folder locally without opening an editor or running the scripts.

The package runs with Stata’s Java runtime, ado and Mata. **No Python installation, API key or AI account is needed for the local features.** DoAI leaves your Stata executable and startup profile alone.

## See it work

[![Play the demo. Stata's Do-file Editor with warnings beside the code, and a review by Claude next to it.](docs/doai-demo.jpg)](https://arehman10.github.io/doai/)

**[Watch the demo](https://arehman10.github.io/doai/)** (1 min 44 s, no sound). It is one take in StataNow 19.5 at recorded speed, with scripted typing and clicks.

- DoAI's local checks mark a misspelled command, a loop header and a comparison while the code is edited. Acting on a missing-value warning then changes a result in the table.
- Claude reviews a second do-file while DoAI scans a whole folder. Codex then reviews the same file. Both see the code only after **Send**.

The film shows version 1.0.0. The picture shows the editor after Claude's review, so some of the labels are Claude's.

## Install in Stata

Paste the command into Stata's Command window as one line.

```stata
net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")
which doai
h doai
doai demo
```

Once the package is listed on SSC, `ssc install doai` installs it too.

**Upgrading from a beta?** Save any drafts and stop the old panel with `doai stop`. Remove the old registration **before** installing the new version. Using `replace` alone can leave duplicate entries in Stata.

```stata
which doai
ado dir
ado uninstall doai
capture program drop doai
net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")
doai status
```

If Stata reports multiple matches, use `ado dir` to identify each DoAI package number. For example, `ado uninstall [3]` applies only if entry 3 is DoAI. Check the list again before removing another entry. Install once after removing the old entries. For an earlier manual copy in PERSONAL, first move your old DoAI files into a backup outside the ado path. Use `which doai` to check the active copy. Keep your review history.

For offline installation, extract the source ZIP and pass the full path of the folder that contains `stata.toc`, `doai.pkg` and `files` to `net install doai, from("...")`.

## Try the practice file

1. Run `doai demo`. The practice code contains two deliberate mistakes in a skipped block.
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
| `br br` | The second `br` in amber | Use `br` to browse everything. Keep both words if `br` names a variable. |
| `gen gen x = 1` | The second `gen` in red | Use `gen x = 1`. The different command `gen gen = 1` creates a variable named `gen` and is valid. |
| `summ summ price` | The second `summ` in amber | Use `summ price` if you meant to summarize price alone. |
| `reg reg price mpg` | The second `reg` in amber | Use `reg price mpg` if price is the outcome. |
| `sumarize price` | The misspelled command | DoAI suggests `summarize`. |
| `zzq` or `zzqnofind` | Each unrecognized command name | Check `which zzq` or `which zzqnofind` in Stata. A custom command can be missing from DoAI’s index. |

The editor gives you a moment to finish the current word. Try adding `gen br = 1` above `br br`. The second word now refers to a variable that DoAI can see, and the warning disappears. Two `br` commands on separate lines are separate statements. The checker does not inspect the dataset in memory or run code. Names found only in the community index get a package note. See `h doai##commands` for the walkthrough.

## Accept a finding you have checked

DoAI reads the code above a comparison. `keep if income > 5000` is flagged on its own, because a missing income also passes the test. After `assert !missing(income)` it is not flagged. It is flagged again if a line in between can bring missing values back, such as `replace income = . if income < 0` or a `merge`.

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

Each finding shows its rule code. `h doai##rules` lists all of them, and `r(ignored)` counts what was left out.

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

The scan checks UTF-8 `.do` and `.ado` files in nested folders, with a 4 MiB limit per file. `r(files)` counts checked scripts and `r(skipped)` reports unreadable or unsupported entries. Omit `saving()` for a summary only. The optional UTF-8 CSV includes the file, line, column, severity, rule, title and detail. Use `saving("review.csv", replace)` to overwrite an earlier report. It may include private names. Keep reports with the project.

Checks cover common syntax and option mistakes, malformed loops, missing-value comparisons, overlapping recodes, merge indicators, variable labels and some calculations that mix units or lose information. They cannot prove that output is correct. Macro expansion, datasets, custom commands and survey definitions can change the meaning of code. The full scan compares common calculations, weights and mappings across related files. The editor checks the current document. Both skip embedded languages and inline data blocks. Try `h doai##scan` for examples you can reproduce.

### Add evidence when you have it

```stata
doai scan using "dofiles", quick
doai scan using "dofiles", dictionary("units.csv")
doai scan using "dofiles", manifest("checksums.csv") root(".") saving("verified.csv")
```

- **Quick** runs the independent file checks. Omit `quick` to also look across files. For example, a normalized weight in one script can shift the median in a later script when cumulative weights are tied. Project checks look at simple expressions, literal names, some local assignments and the order in a shared driver. Restrict the folder to related scripts and check matching names, samples, branches and actual results.
- **Dictionary** adds units, labels and optional unweighted category counts. For example, a reported 15 percent and a fallback of `refund / price` can mix 15 and 0.15 in the same variable. A UTF-8 CSV can start with the example below. Use one row per numeric category. A blank frequency is unknown. Only supply zero for a measured zero. `source` is the input filename. Match the dataset, version and population. You can also use a NADA metadata JSON export with a `variables` array, or a dedicated folder of 1–32 CSV or JSON files. Limits are 12 MB each and 48 MB total. No dictionary is downloaded automatically.
- **Manifest** uses a trusted UTF-8 CSV with `path` and `sha256` columns. Supply a relative file path and 64 hexadecimal characters from the data provider. Choose `root()` as the folder containing those paths. It defaults to the scanned folder or a single script’s parent. DoAI reads listed bytes locally without loading a dataset into Stata. It skips links and rejects absolute paths and parent steps. You can combine `manifest()` and `dictionary()`.
- **Results** include `r(project)` for additional findings, `r(variables)` for distinct dictionary names and `r(hashed)` for completed reads. `r(mismatches)` is a subset of the completed reads. `r(absent)` and `r(unverified)` are separate. Review skipped files and missing metadata before interpreting a clean scan.

```csv
variable,source,unit,label,value,category,frequency
discount,books.dta,percent,Advertised discount,,,
delivery,books.dta,,Delivered,1,Yes,89
delivery,books.dta,,Delivered,2,No,0
```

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

To update, follow the upgrade steps under **Install in Stata**. Check `ado dir` after installation. It should list one DoAI entry.

To remove a single net-managed installation, save drafts, use `doai stop` and then `ado uninstall doai`. Your local review history stays in place.

## Build and test the source

This section is for maintainers. Run from the repository root with the JDK bundled with Stata. Substitute its full `bin/java` path if required. On a separate JDK pass `--sfi=/path/to/sfi-api.jar`.

```text
java Build.java test
java Build.java test bench history verify
```

The first command builds the JAR after offline tests. The second includes synthetic timing and encrypted history tests and compares the build with the shipped JAR. Byte comparison requires the same JDK, sources and resources. The published build uses Stata’s Windows Zulu JDK 21.0.13.1 and targets Java 11. History tests need a file system that permits an owner-only key. Neither test contacts an AI provider.

The net package installs four files. The JAR contains the Java bridge, checker, interfaces, agent, public index and practice resource. The Stata command temporarily extracts two launcher classes. The worker uses the same Java runtime, loads the package into memory, releases the installed JAR and communicates over a private pipe. There is no listening port. See `files/doai.sthlp` for all 17 examples.

## Author

Attique Ur Rehman · Economist, The World Bank, Development Economics (DEC), Enterprise Surveys

[Author page](https://sites.google.com/view/attique-ur-rehman) · [Email](mailto:attique@worldbank.org)
