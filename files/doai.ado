*! version 1.0.0 beta 7   15dec2026   Attique Ur Rehman
program define doai, rclass
    version 17
    // Default to a live connection to the current Do-file Editor.
    gettoken action rest : 0, parse(" ,")
    local action = lower("`action'")
    if inlist("`action'", "", ",", "using") local action watch
    else local 0 `"`macval(rest)'"'
    syntax [using/] [, Provider(string) PORTABLE SAVing(string) MANifest(string) ROOT(string) DICTionary(string) QUICK]
    if "`action'" == "audit" local action scan
    if "`action'" == "portable" {
        local action watch
        local portable portable
    }
    if "`c(os)'" != "Windows" local portable portable
    local provider = lower("`provider'")
    if !inlist("`action'", "watch", "review", "predict", "check", "status", "stop", "menu", "demo", "scan") & !inlist("`action'", "help", "history", "library", "refresh", "dock", "float", "next", "previous", "agent") & !inlist("`action'", "side", "bottom") {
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

    if "`action'" != "scan" & `"`macval(saving)'"' != "" {
        display as error "Use saving() with doai scan using a folder or source file."
        exit 198
    }
    local meta = (`"`macval(manifest)'"' != "" | `"`macval(root)'"' != "" | `"`macval(dictionary)'"' != "")
    if "`action'" != "scan" & (`meta' | "`quick'" != "") {
        display as error "Use manifest(), root(), dictionary() and quick with doai scan."
        exit 198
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
        tempfile control
        tempname job
        file open `job' using `"`control'"', write text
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
    local bridge `"`c(sysdir_stata)'utilities/jar"'
    quietly findfile doai.jar
    local jar `"`r(fn)'"'
    local ver "`c(stata_version)'"
    local pwd `"`c(pwd)'"'
    foreach dir in base site personal plus oldplace {
        local `dir' `"`c(sysdir_`dir')'"'
    }

    // No text from the editor is evaluated as a Stata command.
    tempfile report
    local worker 0
    if "`action'" == "demo" & "`portable'" == "" {
        capture quietly java query
        local jver "`r(version)'"
        if regexm("`jver'", "^([0-9]+)") {
            if real(regexs(1)) < 21 local portable portable
        }
        if "`portable'" == "" {
            quietly findfile doai_practice.do
            local template `"`r(fn)'"'
            tempfile example
            local folder `"`example'-doai"'
            mkdir `"`folder'"'
            copy `"`template'"' `"`folder'/practice.do"'
            doedit `"`folder'/practice.do"'
        }
    }
    // Extract two small launchers. Stata loads them from a temporary
    // directory and leaves the package JAR free for net install, replace.
    tempfile staging
    local dir `"`staging'-doai-bridge"'
    nobreak {
        mkdir `"`dir'"'
        quietly cd `"`dir'"'
        capture quietly unzipfile `"`jar'"', ifilter("(^Doai(Bridge|Worker)[.]class$)")
        local jrc = _rc
        quietly cd `"`pwd'"'
        if !`jrc' {
            capture noisily javacall DoaiBridge send, classpath("`dir'")
            local jrc = _rc
        }
        capture erase `"`dir'/DoaiBridge.class"'
        capture erase `"`dir'/DoaiWorker.class"'
        capture rmdir `"`dir'"'
    }
    if `jrc' | "`worker'" == "0" {
        display as error "DoAI could not start Stata's Java. See help doai##install."
        exit 603
    }
    local ready 0
    local polls = cond("`action'"=="scan", 120000, 1500)
    forvalues i = 1/`polls' {
        capture confirm file `"`report'"'
        if !_rc {
            local ready 1
            continue, break
        }
        if mod(`i',100) == 0 {
            quietly javacall DoaiBridge alive, classpath("`bridge'")
            if "`worker'" == "0" continue, break
        }
        sleep 5
    }
    if !`ready' {
        display as error "DoAI did not respond in time. Check java query and the package installation."
        exit 603
    }
    tempname fh
    file open `fh' using `"`report'"', read text
    file read `fh' header
    // Mata validates all numeric return values before Stata expands them.
    mata: st_local("valid", strofreal((cols(tokens(st_local("header")))==8 | (st_local("action")=="scan" & cols(tokens(st_local("header")))==15)) & all(strtoreal(tokens(st_local("header"))) :< .)))
    if "`valid'" != "1" {
        file close `fh'
        display as error "The DoAI report was incomplete. Please repeat the command."
        exit 498
    }
    tokenize "`header'"
    file read `fh' row
    while r(eof) == 0 {
        if `"`macval(row)'"' != "" display as text _asis `"`macval(row)'"'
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
    }
    return scalar running = `6'
end
