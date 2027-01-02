# DoAI for Stata

DoAI checks your do-file as you type. It points to likely mistakes and explains how to fix them **without running your code**.

These checks run on your computer without an AI account. For an [optional AI review](#ask-for-an-ai-review), you need **Codex** signed in with your ChatGPT account or **Claude Code** signed in with your Claude account.

## Install DoAI

Paste this line into Stata’s **Command** window and press Enter. It works from any folder.

```stata
net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")
```

Type `which doai` to check the installation. Stata should show the location of `doai.ado` and version **1.2.2**.

You need Stata 17 or later with Java 11 or later. Type `java query` to check your Java version.

**Already installed?** Save your work and run `doai stop` if the panel is open. For most updates, run `ado update doai, update`.

**Upgrading from 1.2.1?** Both versions have the same distribution date, so Stata can report that 1.2.1 is up to date. In a fresh Stata session, first check that the package below shows **Java edition 1.2.2** or later.

```stata
net describe doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")
```

Once you see the new version, reinstall DoAI and confirm the active version.

```stata
ado uninstall doai
net install doai, from("https://raw.githubusercontent.com/arehman10/doai/main/")
which doai
```

## Watch DoAI in action

**New in 1.2.2** — In a short bottom panel, select a finding on the left and scroll through its explanation on the right. If DoAI suggests an edit, **Copy** appears at the end.

| [**▶ Inside DoAI, narrated by Lily**](https://arehman10.github.io/doai/lily/) | [**▶ Quick demo in Stata**](https://arehman10.github.io/doai/) |
| :--- | :--- |
| [<img src="docs/lily/cover.png" alt="Watch Lily explain how DoAI spots a missing value in a comparison" width="640">](https://arehman10.github.io/doai/lily/) | [<img src="docs/doai-demo.jpg" alt="Watch DoAI flag mistakes in Stata’s Do-file Editor" width="640">](https://arehman10.github.io/doai/) |
| 9 min 52 sec · With sound · Shows 1.1.0 | 1 min 44 sec · Silent · Shows 1.0.0 |

## Try the practice file

Open the practice file from Stata’s **Command** window. You don’t need a dataset.

```stata
doai demo
```

The file has two deliberate mistakes. Click each one in **Checks** and edit the matching line in the do-file.

1. **Line 8.** Stata treats a missing price as higher than 10,000. To keep the result missing when the price is unknown, add `if !missing(price)` to the end of the line.
2. **Line 10.** Use two equal signs to test whether a car is expensive. Change the line to `count if expensive == 1`.

Both marks should disappear. You can do this without running the practice file.

## Check your own work

| What you want to do | Type in Stata |
| --- | --- |
| Start checking the open do-file as you type | `doai` |
| See the findings in Results | `doai check` |
| Check a saved file | `doai check using "analysis.do"` |
| Check a folder and its subfolders | `doai scan using "dofiles"` |
| Close DoAI | `doai stop` |
| See more examples | `help doai` |

Replace `analysis.do` or `dofiles` with your own file or folder path. If a suggestion is cut off, widen the panel or type `doai check`. Even when DoAI finds no problems, check which observations went into your results.

**No panel in Stata?** Type `doai, portable` and paste your code into the separate editor. Use `doai check, portable` to check that draft. The panel inside Stata requires 64-bit Windows, Java 21 or later and an English Do-file Editor. Mac and Linux support is in preview.

## Ask for an AI review

Install and sign in to one of these tools on the computer where you run Stata.

| Account | What you need | What to type in Stata |
| --- | --- | --- |
| ChatGPT | Your ChatGPT desktop app may already include **Codex**. | `doai review, provider(codex)` |
| Claude | You may need to install **Claude Code** separately even if you have Claude Desktop. | `doai review, provider(claude)` |

Select the lines you want reviewed before you type the command. If you select nothing, the preview includes the whole do-file. Check the preview for confidential information before you click **Send**.

To ask a question about your code, type `doai agent`.

[Changes in 1.2.1](https://github.com/arehman10/doai/releases/tag/v1.2.1) · [More examples](https://github.com/arehman10/doai/blob/v1.2.0/README.md#where-additional-checks-matter) · [AI and privacy](https://github.com/arehman10/doai/blob/v1.2.0/README.md#compatibility-and-privacy) · [Build instructions](https://github.com/arehman10/doai/blob/v1.2.0/README.md#build-and-test-the-source)

**[Attique Ur Rehman](https://sites.google.com/view/attique-ur-rehman)** · Economist, The World Bank, Development Economics (DEC), Enterprise Surveys · [Email](mailto:attique@worldbank.org)
