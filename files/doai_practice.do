* DoAI practice  |  Run only if the add-on is installed
capture which doai
if !_rc doai

* Practice only. Stata skips this block when you run the file.
if 0 {
    sysuse auto, clear
    generate byte expensive = price >= 10000
    
    count if expensive = 1
}

* Click the blank line above count for a prediction.
* Fix the comparison, then decide how to treat a missing price.
* To keep your changes, save a copy of this file.
