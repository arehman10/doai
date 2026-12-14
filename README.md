# DoAI for Stata

**Public beta** · Check a do-file as you write, see why a line was flagged, and preview a suggested next line. Local checks work without an AI account.

## Install from GitHub

Run these commands in the Stata Command window. Install once and use `doai` from any project on the same Stata ado path.

```stata
net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")
h doai
doai demo
```

Already have a copy? Run `which doai` first. A manual installation in PERSONAL can take precedence over a net installation. Keep one copy.

## Check your first file

The practice file contains two deliberate mistakes. Leave it unrun. In Stata, type `doai check` followed by `return list`. Expect one error and one warning.

- On line 10, use `count if expensive == 1` to compare two values.
- On line 8, use `gen byte expensive = price >= 10000 if !missing(price)` to leave the flag missing for an unknown price.
- On the blank line above `count`, pause to see a prediction. Choose **Insert** to accept it. Undo works in the editor.

Run `doai check` again after fixing both lines. The report should be clear. See `h doai##examples` for more examples.

### Why a loop returns r(198)

The header `forval x = 1 2 3{` gives a list where Stata expects a range. In the body, `di as tex` is invalid too. The following loop prints 1, 2 and 3.

```stata
forvalues x = 1/3 {
    display as text "y = `x'"
}
```

For an explicit list, use `foreach x in 1 4 8 {` as the header. See `h doai##loop` and Stata's [forvalues](https://www.stata.com/manuals/pforvalues.pdf) and [display](https://www.stata.com/manuals/pdisplay.pdf) references.

## Choose a workflow

| Command | What it does |
| --- | --- |
| `doai` | Starts local checks. On Windows, follows the active Stata editor tab, including unsaved edits. On Mac and Linux, opens a separate DoAI editor. |
| `doai float` or `doai dock` | Moves the checks between a separate side panel and the editor. |
| `doai check using "analysis.do"` | Checks the saved file once and prints local findings in Results. Substitute your filename. |
| `doai watch using "analysis.do"` | Follows changes when you save. In the portable editor, use **Edit copy** to begin a draft, then **Save copy** with a new filename. |
| `doai library` or `doai refresh` | Looks up command names or refreshes the catalogue. |
| `doai status` or `doai stop` | Reports the connection and requirements, or closes the checking panel for this Stata session. |

### Requirements and platform status

Use Stata 17 or newer with 64-bit Python 3.10 or newer. The graphical editors require Tk. The portable commands use [Stata's Python integration](https://www.stata.com/manuals/ppystataintegration.pdf). Run `python query` to check the interpreter.

- **Windows, tested.** English StataNow/MP 19.5 was used for native editor and portable tests. The native panel looks for `pythonw.exe` beside Stata's Python or in a local Codex runtime. You can set `global DOAI_PYTHON "C:/Python312/pythonw.exe"` using the actual path. The portable route can select the local interpreter for this session if none is configured.
- **Mac and Linux, preview.** The same command opens DoAI's own editor. Paste a draft or watch a saved file. DoAI cannot read unsaved tabs in Stata's native editor on these systems. The portable route has been tested on Windows and still needs validation on native Mac and Linux systems. For a headless machine, use `doai check using "analysis.do"`.
- On Windows, try `doai demo, portable`. Add `, portable` to commands targeting that editor, including `doai check, portable` and `doai stop, portable`.

## What stays local

Local checks and next-line suggestions do not send your code anywhere. Checks read the whole active document, up to 4 MiB, without executing it. They recognize common syntax errors, use installed help for option suggestions, and can flag valid code or miss errors. Macro expansion, dataset contents and statistical validity require additional checks.

The public command index updates separately via Zenodo, without sending source text or search terms. The bundled index derives from [Gaurav Sood's CC0 Stata Command Index](https://zenodo.org/records/22809256). A package name in the index does not mean it is installed.

## Optional AI

`doai review, provider(codex)` and `doai review, provider(claude)` open previews. A signed-in Codex or Claude Code CLI is required. The default model is the CLI default. Online requests can count against usage limits and charges. Review the full prompt and remove confidential information before sending. Automatic AI is off by default and available only in the native Windows panel.

Requests and replies are encrypted locally. `doai history` shows the records and `doai status` shows their directory. Windows uses DPAPI. On Mac and Linux, optional AI requires the Python `cryptography` package. Protect the local Keys and Reviews folders. See `h doai##privacy`.

## Update or remove

Save any portable drafts and stop DoAI before updating a net-managed installation.

```stata
doai stop
net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/") replace
capture program drop doai
doai
```

To remove a net-managed copy, stop the panel and run `ado uninstall doai`. This keeps your review history. The package does not modify Stata's executable or startup profile.

## Author

Attique Ur Rehman · Economist, The World Bank, Development Economics (DEC), Enterprise Surveys

[Author page](https://sites.google.com/view/attique-ur-rehman) · [Email](mailto:attique@worldbank.org)
