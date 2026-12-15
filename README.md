# DoAI for Stata

**Java edition · 1.0.0 beta 1**

DoAI checks a Stata do-file while you type. It marks likely problems on their lines, suggests a next command and lets you ask a signed-in coding agent for help. You can check a whole folder locally without opening an editor or running the scripts.

The package runs with Stata’s Java runtime, ado and Mata. **No Python installation, API key or AI account is needed for the local features.** DoAI leaves your Stata executable and startup profile alone.

## Install in Stata

For a **new installation**, paste the first command into the Command window as one line.

```stata
net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")
which doai
h doai
doai demo
```

**Upgrading from the earlier Python beta?** The package file list changed. Save any drafts and stop the old panel. For an old copy installed with `net install`, remove it **before** installing the Java edition. Using `replace` alone can leave both registrations in Stata.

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

For a loop such as `forval x = 1 2 3{`, Stata expects a range with a slash or a step. The checker also recognizes a separate display-style error on the next line. Try this correction.

```stata
forvalues x = 1/3 {
    display as text "y = `x'"
}
```

Use `foreach x in 1 4 8 {` instead when the values form an explicit list. See `h doai##loop` for both examples.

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

The scan checks UTF-8 `.do` and `.ado` files in nested folders, with a 4 MiB limit per file. `r(files)` counts checked scripts and `r(skipped)` reports unreadable or unsupported entries. Omit `saving()` for a summary only. The optional UTF-8 CSV uses a new filename and includes the file, line, column, severity, rule, title and detail. It may include private names. Keep reports with the project.

Checks cover common syntax and option mistakes, malformed loops, missing-value comparisons, overlapping recodes, merge indicators, variable labels and some calculations that mix units or lose information. They cannot prove that output is correct. Macro expansion, datasets, custom commands and survey definitions can change the meaning of code. DoAI checks files separately and skips embedded languages and inline data blocks. See `h doai##scan`.

## Compatibility and privacy

- **Stata 17 or later** with Java 11 or later. Run `java query` to check the configured runtime. The package uses [Stata’s Java integration](https://www.stata.com/stata17/java-integration/) and a prebuilt JAR. No compilation is required to use it.
- **Native Windows panel** tested with English StataNow/MP 19.5, 64-bit Windows and Stata’s Java 21 runtime. The adapter reads the active Do-file Editor through Windows controls. It reserves space next to the code. With different display scaling between applications, an owned panel occupies the reserved area. This is an add-on outside Stata’s own editor implementation. A different Stata build, language, layout or scaling can affect docking. Use `doai float` or `doai, portable` if needed.
- **Portable editor** tested on Windows. macOS and Linux remain previews pending native testing. The portable editor works on its own draft or a saved file. It cannot follow unsaved edits in Stata’s native editor there. Saved-file checking and folder scanning need no graphical display.
- **Local checks and predictions** run without sending source to an AI provider. The open panel reindexes installed help and commands about every five minutes. It checks for updated public command metadata when the cache is at least a week old. The index is derived from [Gaurav Sood’s CC0 Stata Command Index](https://zenodo.org/records/22809256). A background refresh contacts Zenodo without your code or search terms. It installs no packages. Custom ado paths and unindexed commands can be missed.
- **Optional AI** uses the signed-in [Codex](https://developers.openai.com/codex/noninteractive/) or [Claude Code](https://code.claude.com/docs/en/headless) client. DoAI looks for the local command-line programs, including supported desktop installation locations. It does not read open chats. A chat app alone may lack the required client. Use `codex login status` or `claude auth status` to confirm your subscription sign-in. No direct API integration is required. Choose a model or leave it at the client default. The reply shows the model if reported. Plan limits and provider data policies apply.
- **Review the outgoing prompt.** Selection is the default when text is selected. Otherwise the prompt can include the entire document, including comments and literal values. A full-document follow-up may include the last three exchanges on the same tab, client and model. The limit is 160,000 source characters and 1,200 question characters. Check for private text. The guards for common credentials and inline data are incomplete. DoAI never runs a model answer.
- **Auto review is off initially.** On a native Windows tab, choose New chat, clear the selection, preview with a blank question and confirm Auto. This explicitly authorizes future whole-tab requests after edits. DoAI waits for 12 idle seconds and sends at most once a minute, up to 10 times. Closing Agent, pausing, switching tabs or a failed request stops Auto.
- **History.** The command-line clients offer no per-request API storage field here. DoAI records requests and replies locally in encrypted files. On supported Windows systems it uses Windows data protection. The portable fallback needs an owner-only key for AES-GCM. Use `doai history` to read entries and `doai status` to locate them. Protect the logs and key material. The provider may also keep records.

## Later updates and removal

For an existing Java installation with the same package contents, save drafts first and use

```stata
doai stop
net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/") replace
capture program drop doai
doai status
```

Use `ado uninstall doai` to remove a single net-managed installation after stopping the panel. Your local review history stays in place.

## Build and test the source

This section is for maintainers. Run from the repository root with the JDK bundled with Stata. Substitute its full `bin/java` path if required. On a separate JDK pass `--sfi=/path/to/sfi-api.jar`.

```text
java Build.java test
java Build.java test bench history verify
```

The first command builds the JAR after offline tests. The second includes synthetic timing and encrypted history tests and compares the build with the shipped JAR. Byte comparison requires the same JDK, sources and resources. The published build uses Stata’s Windows Zulu JDK 21.0.13 and targets Java 11. History tests need a file system that permits an owner-only key. Neither test contacts an AI provider.

The net package installs four files. The JAR contains the Java bridge, checker, interfaces, agent, public index and practice resource. The Stata command temporarily extracts two launcher classes. The worker uses the same Java runtime, loads the package into memory, releases the installed JAR and communicates over a private pipe. There is no listening port. See `files/doai.sthlp` for all 12 examples.

## Author

Attique Ur Rehman · Economist, The World Bank, Development Economics (DEC), Enterprise Surveys

[Author page](https://sites.google.com/view/attique-ur-rehman) · [Email](mailto:attique@worldbank.org)
