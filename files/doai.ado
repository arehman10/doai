*! version 1.2.2   02jan2027   Attique Ur Rehman
program define doai, rclass
    version 17
    // Default to a live connection to the current Do-file Editor.
    gettoken action rest : 0, parse(" ,")
    local action = lower("`action'")
    if inlist("`action'", "", ",", "using") local action watch
    else local 0 `"`macval(rest)'"'
    syntax [using/] [, Provider(string) PORTABLE SAVing(string asis) MANifest(string) ROOT(string) DICTionary(string) QUICK IGNore(string)]
    if "`action'" == "audit" local action scan
    if "`action'" == "portable" {
        local action watch
        local portable portable
    }
    if "`c(os)'" != "Windows" local portable portable
    local provider = lower("`provider'")
    if !inlist("`action'", "watch", "review", "predict", "check", "status", "stop", "menu", "demo", "scan") & ///
        !inlist("`action'", "help", "history", "library", "refresh", "dock", "float", "next", "previous", "agent") & ///
        !inlist("`action'", "side", "bottom") {
        display as error "Unknown action. Type help doai for examples."
        exit 198
    }
    if !inlist("`provider'", "", "codex", "claude") {
        display as error "Choose provider(codex) or provider(claude)."
        exit 198
    }
    if "`provider'" != "" & !inlist("`action'", "watch", "review", "predict", "demo", "agent") {
        display as error "The provider option applies to watch, review, predict, agent or demo."
        exit 198
    }
    if `"`macval(using)'"' != "" & !inlist("`action'", "watch", "review", "check", "status", "agent", "scan") {
        display as error "Use a filename with watch, review, check, agent, scan or status."
        exit 198
    }

    local replace
    if `"`macval(saving)'"' != "" {
        if !inlist("`action'", "scan", "demo") {
            display as error "Use saving() with doai scan or doai demo."
            exit 198
        }
        doai_saving `macval(saving)'
    }
    if "`ignore'" != "" & !inlist("`action'", "check", "scan") {
        display as error "Use ignore() with doai check or doai scan. In a do-file, write // doai: ignore CODE."
        exit 198
    }
    local meta = (`"`macval(manifest)'"' != "" | `"`macval(root)'"' != "" | `"`macval(dictionary)'"' != "")
    if "`action'" != "scan" & (`meta' | "`quick'" != "") {
        display as error "Use manifest(), root(), dictionary() and quick with doai scan."
        exit 198
    }
    // Stata gives each command the same temporary names again. After Break, the
    // worker can still hold the names of the stopped call, so take other ones.
    local call = mod(0$DOAI_CALL, 20) + 1
    global DOAI_CALL `call'
    forvalues i = 1/`call' {
        tempfile control report
    }
    if "`action'" == "scan" {
        if `"`macval(root)'"' != "" & `"`macval(manifest)'"' == "" {
            display as error "Use root() with manifest()."
            exit 198
        }
        if `meta' & "`quick'" != "" {
            display as error "Use quick without metadata options."
            exit 198
        }
        // A cached older bridge must never silently ignore an extended request.
        if `meta' | "`quick'" != "" local provider project
        if `"`macval(using)'"' == "" {
            display as error "Specify a folder or source file after doai scan using."
            exit 198
        }
        tempname job
        quietly file open `job' using `"`control'"', write text replace
        file write `job' "scan" _n
        file close `job'
    }
    if "`action'" == "help" {
        help doai
        exit
    }
    if "`action'" == "menu" {
        if "`c(mode)'" == "batch" {
            display as error "Run doai menu from an interactive Stata session."
            exit 198
        }
        if "$DOAI_USER_MENU" != "1" {
            window menu append submenu "stUser" "DoAI"
            window menu append item "DoAI" "Show live checks" "doai"
            window menu append item "DoAI" "Dock in the editor" "doai dock"
            window menu append item "DoAI" "Place on the right" "doai side"
            window menu append item "DoAI" "Place below the code" "doai bottom"
            window menu append item "DoAI" "Show floating panel" "doai float"
            window menu append item "DoAI" "Next issue" "doai next"
            window menu append item "DoAI" "Previous issue" "doai previous"
            window menu append item "DoAI" "Ask the coding agent..." "doai agent"
            window menu append item "DoAI" "Review with Codex..." "doai review, provider(codex)"
            window menu append item "DoAI" "Review with Claude..." "doai review, provider(claude)"
            window menu append item "DoAI" "Predict next code..." "doai predict"
            window menu append item "DoAI" "Check in Results" "doai check"
            window menu append item "DoAI" "Command library" "doai library"
            window menu append item "DoAI" "Review history" "doai history"
            window menu append item "DoAI" "Practice file" "doai demo"
            window menu append item "DoAI" "Close panels" "doai stop"
            window menu append item "DoAI" "Help" "help doai"
            window menu refresh
            global DOAI_USER_MENU 1
        }
        display as text "DoAI is on Stata's User menu for this session."
        exit
    }

    if "`action'" != "scan" & `"`macval(using)'"' != "" {
        confirm file `"`macval(using)'"'
        if lower(substr(`"`macval(using)'"',-3,.)) != ".do" & lower(substr(`"`macval(using)'"',-4,.)) != ".ado" {
            display as error "Specify a .do or .ado file, including its extension."
            exit 198
        }
    }
    quietly findfile doai.jar
    local jar `"`r(fn)'"'
    local ver "`c(stata_version)'"
    local pwd `"`c(pwd)'"'
    // The file can also sit in the working folder, where findfile gives ./doai.jar.
    if substr(`"`jar'"', 1, 1) == "." local jar `"`pwd'/`jar'"'
    foreach dir in base site personal plus oldplace {
        local `dir' `"`c(sysdir_`dir')'"'
    }

    // No text from the editor is evaluated as a Stata command.
    capture erase `"`report'"'
    local worker 0
    if "`action'" == "demo" & `"`macval(saving)'"' != "" {
        doai_folder folder -doai
        capture noisily {
            doai_unzip `"`jar'"' `"`folder'"' doai_practice.do
            quietly copy `"`folder'/doai_practice.do"' `"`macval(saving)'"', `replace'
        }
        local rc = _rc
        capture erase `"`folder'/doai_practice.do"'
        capture rmdir `"`folder'"'
        if `rc' exit `rc'
        display as text "Practice file saved as " as result `"`macval(saving)'"'
        exit
    }
    if "`action'" == "demo" & "`portable'" == "" {
        capture quietly java query
        local jver "`r(version)'"
        if regexm("`jver'", "^([0-9]+)") {
            if real(regexs(1)) < 21 local portable portable
        }
        if "`portable'" == "" {
            doai_folder folder -doai
            doai_unzip `"`jar'"' `"`folder'"' doai_practice.do
            copy `"`folder'/doai_practice.do"' `"`folder'/practice.do"'
            erase `"`folder'/doai_practice.do"'
            doedit `"`folder'/practice.do"'
        }
    }
    // The bridge stays in a temporary folder while Stata is open, so later
    // calls skip the unzip step. Never name a folder without the class:
    // until discard, Stata looks for it only in the first folder named.
    local home
    local again
    local dir `"$DOAI_BRIDGE"'
    if `"`dir'"' != "" {
        capture confirm file `"`dir'/DoaiBridge.class"'
        if !_rc {
            local again 1
            capture javacall DoaiBridge send, classpath("`dir'")
        }
        if _rc local worker 0
    }
    if "`worker'" == "0" {
        // Extract two small launchers. This leaves the package JAR free
        // for net install, replace.
        nobreak {
            if "`again'" == "" doai_folder dir -doai-bridge
            else capture mkdir `"`dir'"'
            capture doai_unzip `"`jar'"' `"`dir'"' Doai(Bridge|Worker)[.]class
            local jrc = _rc
            if !`jrc' {
                capture noisily javacall DoaiBridge send, classpath("`dir'")
                local jrc = _rc
            }
            if `jrc' | "`worker'" == "0" | `"`home'"' != `"`dir'"' {
                capture erase `"`dir'/DoaiWorker.class"'
                if `"`home'"' == "" & !`jrc' & "`worker'" != "0" local home `"`dir'"'
                else {
                    capture erase `"`dir'/DoaiBridge.class"'
                    capture rmdir `"`dir'"'
                }
            }
            global DOAI_BRIDGE `"`home'"'
        }
        if `jrc' | "`worker'" == "0" {
            display as error "DoAI could not start Stata's Java. See help doai##install."
            exit 603
        }
        local dir `"`home'"'
    }
    // Wait in short steps inside Java, so Break still works between them.
    local ready 0
    local reportfailed 0
    // A do-file of 90,000 lines needs more than 8 seconds.
    local polls = cond(inlist("`action'", "check", "scan"), 6000, 80)
    forvalues i = 1/`polls' {
        capture quietly javacall DoaiBridge await, classpath("`dir'")
        if _rc {
            // An older bridge stays loaded after an update until Stata restarts.
            sleep 100
            capture confirm file `"`report'"'
            local ready = !_rc
        }
        if `ready' | "`worker'" == "0" continue, break
    }
    if !`ready' {
        if `reportfailed' {
            display as error "DoAI could not write its reply. Check your temporary folder."
            if "`action'" == "scan" & `"`macval(saving)'"' != "" {
                display as error "The CSV may already have been saved. Check it before repeating the scan."
            }
            exit 603
        }
        display as error "DoAI did not respond in time. Check java query and the package installation."
        exit 603
    }
    tempname fh text
    capture file open `fh' using `"`report'"', read text
    if _rc {
        // A virus scanner can hold a new file for a moment.
        sleep 200
        file open `fh' using `"`report'"', read text
    }
    file read `fh' header
    // Mata validates all numeric return values before Stata expands them.
    mata: st_local("valid", strofreal((anyof((8,9), cols(tokens(st_local("header")))) | (st_local("action")=="scan" & anyof((15,16), cols(tokens(st_local("header")))))) & all(strtoreal(tokens(st_local("header"))) :< .)))
    if "`valid'" != "1" {
        file close `fh'
        display as error "The DoAI report was incomplete. Please repeat the command."
        exit 498
    }
    tokenize "`header'"
    // The last value is new in 1.0.0. An older bridge does not send it.
    local words : word count `header'
    local ignored
    if inlist(`words', 9, 16) local ignored : word `words' of `header'
    if "`ignored'" == "" & "`ignore'`replace'" != "" {
        file close `fh'
        display as error "Restart Stata to finish updating DoAI, then repeat the command."
        exit 498
    }
    file read `fh' row
    while r(eof) == 0 {
        // The text goes through a scalar. In a string, Stata would expand a macro of the
        // do-file, and an apostrophe in quotes would end the string.
        mata: st_strscalar("`text'", st_local("row"))
        if scalar(`text') != "" display as text _asis scalar(`text')
        file read `fh' row
    }
    file close `fh'
    if `1' != 0 exit 498
    if inlist("`action'", "check", "scan") {
        return scalar issues = `2'
        return scalar errors = `3'
        return scalar warnings = `4'
        return scalar notes = `2'-`3'-`4'
        return scalar lines = `5'
        if "`action'" == "scan" {
            return scalar files = `7'
            return scalar skipped = `9'
            return scalar project = `10'
            return scalar hashed = `11'
            return scalar mismatches = `12'
            return scalar absent = `13'
            return scalar unverified = `14'
            return scalar variables = `15'
        }
        else return scalar first = `7'
        return scalar check_ms = `8'/1000
        if "`ignored'" != "" return scalar ignored = `ignored'
    }
    return scalar running = `6'
end

// Read "name" and "name, replace". The name can contain spaces.
program define doai_saving
    version 17
    _parse comma file 0 : 0
    syntax [, REPLACE]
    gettoken name rest : file, quotes
    // In blocks, because Stata expands the command after a one-line if twice.
    if `"`macval(rest)'"' == "" {
        local file `macval(file)'
    }
    else {
        local file = strtrim(`"`macval(file)'"')
    }
    if `"`macval(file)'"' == "" {
        display as error "Specify a filename in saving()."
        exit 198
    }
    c_local saving `"`macval(file)'"'
    c_local replace `replace'
end

// Make a temporary folder. Stata can offer the same name again while an
// earlier folder is still in use, so try the next number.
program define doai_folder
    version 17
    args result ending
    tempfile base
    local rc 693
    forvalues i = 1/999 {
        local path `"`base'-`i'`ending'"'
        capture mkdir `"`path'"'
        local rc = _rc
        if !`rc' continue, break
    }
    if `rc' {
        display as error "DoAI could not create a temporary folder."
        exit `rc'
    }
    c_local `result' `"`path'"'
end

// Take named entries out of the package JAR and return to the user's folder.
program define doai_unzip
    version 17
    args jar folder entry
    local pwd `"`c(pwd)'"'
    nobreak {
        quietly cd `"`folder'"'
        capture quietly unzipfile `"`jar'"', ifilter("(^`entry'$)") replace
        local rc = _rc
        quietly cd `"`pwd'"'
    }
    if `rc' exit `rc'
end
