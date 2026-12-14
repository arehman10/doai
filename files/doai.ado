*! DoAI for the Stata Do-file Editor
program define doai, rclass
    version 17
    // Default to a live connection to the current Do-file Editor.
    gettoken action rest : 0, parse(" ,")
    local action = lower("`action'")
    if inlist("`action'", "", ",", "using") local action watch
    else local 0 `"`macval(rest)'"'
    syntax [using/] [, Provider(string) PORTABLE]
    if "`action'" == "portable" {
        local action watch
        local portable portable
    }
    if "`c(os)'" != "Windows" local portable portable
    local provider = lower("`provider'")
    if !inlist("`action'", "watch", "review", "predict", "check", "status", "stop", "menu", "demo") & !inlist("`action'", "help", "history", "library", "refresh", "dock", "float") {
        display as error "Unknown action. Type help doai for examples."
        exit 198
    }
    if !inlist("`provider'", "", "codex", "claude") {
        display as error "Choose provider(codex) or provider(claude)."
        exit 198
    }
    if "`provider'" != "" & !inlist("`action'", "watch", "review", "predict", "demo") {
        display as error "The provider option applies to watch, review, predict or demo."
        exit 198
    }
    if `"`macval(using)'"' != "" & !inlist("`action'", "watch", "review", "check", "status") {
        display as error "A filename is valid only with watch, review, check or status."
        exit 198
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
            window menu append item "DoAI" "Show floating panel" "doai float"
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

    quietly findfile doai.ado
    local root = substr(`"`r(fn)'"', 1, strlen(`"`r(fn)'"') - strlen("doai.ado"))
    // Stata keeps the Python modules in PLUS/py and the help and demo in PLUS/d.
    // Also accept a complete flat copy in a site or personal ado directory.
    local app `"`root'doai_main.py"'
    capture confirm file `"`app'"'
    if _rc {
        local folder = subinstr(`"`root'"', "\", "/", .)
        if lower(substr(`"`folder'"', -3, .)) == "/d/" {
            local folder = substr(`"`folder'"', 1, strlen(`"`folder'"') - 2)
            local app `"`folder'py/doai_main.py"'
        }
    }
    local folder = substr(`"`app'"',1,strlen(`"`app'"')-strlen("doai_main.py"))
    local bridge `"`folder'doai_portable.py"'
    local examplefile `"`root'doai_practice.do"'
    if `"`macval(using)'"' != "" {
        confirm file `"`macval(using)'"'
        if lower(substr(`"`macval(using)'"',-3,.)) != ".do" & lower(substr(`"`macval(using)'"',-4,.)) != ".ado" {
            display as error "Specify a .do or .ado file, including its extension."
            exit 198
        }
    }

    tempfile report
    if "`portable'" != "" {
        confirm file `"`bridge'"'
        capture quietly python query
        if !_rc {
            local exe `"`r(execpath)'"'
            local pythonver "`r(version)'"
        }
        // Portable on Windows is explicit. Only when Stata has no configured
        // Python, try the existing local runtime for this session alone.
        if `"`macval(exe)'"' == "" & "`c(os)'" == "Windows" {
            local home : environment USERPROFILE
            local probe `"$DOAI_PYTHON"'
            if `"`macval(probe)'"' == "" {
                local probe `"`home'\.cache\codex-runtimes\codex-primary-runtime\dependencies\python\python.exe"'
            }
            if lower(substr(`"`macval(probe)'"',-11,.)) == "pythonw.exe" {
                local probe = substr(`"`macval(probe)'"',1,strlen(`"`macval(probe)'"')-11)+"python.exe"
            }
            capture confirm file `"`macval(probe)'"'
            if !_rc {
                capture quietly python set exec `"`macval(probe)'"'
                if !_rc {
                    quietly python query
                    local exe `"`r(execpath)'"'
                    local pythonver "`r(version)'"
                    display as text "DoAI selected the local Python for this Stata session only."
                }
            }
        }
        if `"`macval(exe)'"' == "" | !regexm("`pythonver'", "^3[.]([0-9]+)") {
            display as error "Configure Python 3.10 or newer with python set exec. See help doai##install."
            exit 601
        }
        local minor = real(regexs(1))
        if `minor' < 10 {
            display as error "DoAI requires Python 3.10 or newer. See help doai##install."
            exit 198
        }
        local version "`c(stata_version)'"
        foreach dir in base site personal plus oldplace {
            local root_`dir' `"`c(sysdir_`dir')'."'
        }
        local folder `"`c(pwd)'"'
        // Pass paths as Stata locals. Never interpolate user code in a command.
        capture noisily python script `"`bridge'"'
        if _rc {
            display as error "Could not start portable DoAI. See help doai##install."
            exit 498
        }
    }
    else {
        confirm file `"`app'"'
        // Use the user's override, the Python known to Stata, or the local Codex runtime.
        local python `"$DOAI_PYTHON"'
        if `"`macval(python)'"' == "" {
            capture quietly python query
            if !_rc {
                local exe `"`r(execpath)'"'
                local version `"`r(version)'"'
                local arch `"`r(arch)'"'
                if regexm("`version'", "^3[.]([0-9]+)") {
                    local minor = real(regexs(1))
                    if `minor' >= 10 & "`arch'" == "64-bit" & lower(substr(`"`macval(exe)'"', -10, .)) == "python.exe" {
                        local guess = substr(`"`macval(exe)'"', 1, strlen(`"`macval(exe)'"') - 10) + "pythonw.exe"
                        capture confirm file `"`macval(guess)'"'
                        if !_rc local python `"`macval(guess)'"'
                    }
                }
            }
        }
        if `"`macval(python)'"' == "" {
            local home : environment USERPROFILE
            local python `"`home'\.cache\codex-runtimes\codex-primary-runtime\dependencies\python\pythonw.exe"'
        }
        capture confirm file `"`macval(python)'"'
        if _rc {
            display as error "DoAI needs 64-bit Windows Python 3.10 or newer with Tk."
            display as error "Set global DOAI_PYTHON to the full path of pythonw.exe. See help doai##install."
            exit 601
        }

        if "`action'" == "demo" {
            // A fresh practice folder keeps recovery files away from the installed template.
            tempfile example
            local stamp = subinstr("`c(current_time)'", ":", "", .)
            local folder `"`example'-doai-`stamp'"'
            mkdir `"`folder'"'
            copy `"`examplefile'"' `"`folder'\practice.do"'
            doedit `"`folder'\practice.do"'
            local action watch
        }

        local args `"--mode `action' --stata `c(stata_version)' --roots "`c(sysdir_base)'." "`c(sysdir_site)'." "`c(sysdir_personal)'." "`c(sysdir_plus)'." "`c(sysdir_oldplace)'.""'
        if "`provider'" != "" local args "`args' --provider `provider'"
        if `"`macval(using)'"' != "" {
            local args `"`args' --file "`macval(using)'""'
        }

        // winexec starts the helper directly. Never pass source code to a shell.
        if !inlist("`action'", "check", "status", "stop") {
            winexec "`python'" -I -B "`app'" `macval(args)'
            exit
        }

        // Local checks return an atomically published, plain-text result.
        winexec "`python'" -I -B "`app'" `macval(args)' --result "`report'"
    }
    local ready 0
    forvalues tries = 1/150 {
        capture confirm file "`report'"
        if !_rc {
            local ready 1
            continue, break
        }
        sleep 100
    }
    if !`ready' {
        display as error "DoAI did not return a result within 15 seconds."
        exit 603
    }
    tempname fh
    file open `fh' using "`report'", read text
    file read `fh' header
    tokenize "`header'"
    file read `fh' row
    while r(eof) == 0 {
        display as text _asis `"`macval(row)'"'
        file read `fh' row
    }
    file close `fh'
    if `1' != 0 exit 498
    if "`action'" == "check" {
        return scalar issues = `2'
        return scalar errors = `3'
        return scalar warnings = `4'
        return scalar lines = `5'
    }
    if inlist("`action'", "status", "check") return scalar running = `6'
end
