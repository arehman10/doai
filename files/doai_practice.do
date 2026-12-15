* DoAI practice | Which cars cost at least $10,000? | 15 Dec 2026
* Start with doai demo. Click the blank line above count for a prediction.
* Fix the two underlines. Run this whole file to check your answer.

* Stata skips this puzzle. The worked examples below use made-up data.
if 0 {
    * What happens when the seller leaves price blank?
    generate byte expensive = price >= 10000
    
    count if expensive = 1
}

* On line 8, add if !missing(price). On line 10, compare with ==.
* Try doai check in the Command window. Both marks should disappear.
* Save a copy if you want to keep your edits.

version 17
local cutoff 10000

* 1. Build twelve car listings in a temporary frame
* ------------------------------------------------
* Your current data stay in their own frame. No file is saved.
tempname cars
frame create `cars'
frame `cars' {
    set obs 12
    generate int listing = _n
    generate byte dealer = ceil(listing / 4)
    generate int price = 6000 + 800 * listing
    replace price = .  if listing == 6
    replace price = .a if listing == 12

    isid listing
    assert inrange(dealer, 1, 3)
    list listing dealer price, sepby(dealer) noobs

    // How many prices are unknown? Both . and .a count.
    count if missing(price)
    local unknown = r(N)
    assert `unknown' == 2

    * 2. Keep unknown prices out of the denominator
    * --------------------------------------------
    generate byte expensive = price >= `cutoff' if !missing(price)
    tabulate expensive, missing
    count if expensive == 1
    local high = r(N)
    count if !missing(expensive)
    local known = r(N)
    assert `known' == 10
    if `cutoff' == 10000 assert `high' == 6

    // A missing price is larger than any finite number in Stata.
    // Without the guard, both unknowns enter the high-price group.
    display as text "At least " as result %7.0fc `cutoff' ///
        as text " among priced cars   " as result `high' " of " `known'
    display as text "Share of priced cars       " ///
        as result %5.1f (100 * `high' / `known') "%"

    * 3. Compare dealers and check each group's base
    * ---------------------------------------------
    bysort dealer (listing): egen priced = count(price)
    by dealer: egen above = total(expensive)
    generate double pct_high = 100 * above / priced if priced > 0 & priced < .
    egen byte show_dealer = tag(dealer)
    format pct_high %6.1f
    list dealer priced above pct_high if show_dealer, noobs
    assert above <= priced

    // Pool counts once. A small dealer gets less weight in this share.
    quietly summarize priced if show_dealer, meanonly
    local denominator = r(sum)
    quietly summarize above if show_dealer, meanonly
    local numerator = r(sum)
    assert `numerator' == `high' & `denominator' == `known'

    * 4. Use a range for consecutive dealers and a list for cutoffs
    * ------------------------------------------------------------
    // Try forval d = 1 2 3{ in a blank draft and inspect the red mark.
    forvalues d = 1/3 {
        quietly summarize price if dealer == `d', meanonly
        display as text "Dealer `d'   mean price " as result %9.2fc r(mean)
    }

    foreach limit in 8000 10000 13000 {
        quietly count if price >= `limit' & !missing(price)
        display as text "At least `limit'   " as result r(N) as text " listings"
    }

    * 5. Convert percentages to amounts and check the units
    * ----------------------------------------------------
    generate byte discount_pct = dealer * 5
    generate double discount = price * discount_pct / 100
    generate double offer = price - discount
    assert offer == 9000 if listing == 5
    assert offer <= price if !missing(price)
    list listing price discount_pct discount offer in 4/7, noobs

    * 6. Keep special responses before cleaning negative codes
    * -------------------------------------------------------
    // Here -7 means the seller declined. Other negatives are invalid.
    generate int days = 2 * listing
    replace days = -7 if listing == 2
    replace days = -1 if listing == 9
    replace days = .d if days == -7
    replace days = .  if days < 0
    assert days == .d if listing == 2
    assert days == .  if listing == 9

    // Swap the last two replace lines in a copy and run doai check.
    // The order matters. Put them back before running the example.

    * 7. Count observations that actually receive a weight
    * ----------------------------------------------------
    generate double weight = 1 + mod(listing, 3)
    replace weight = 0 if listing == 1
    replace weight = . if listing == 3
    generate byte sample = !missing(price, weight) & weight > 0
    count if sample
    local contributors = r(N)
    assert `contributors' == 8
    quietly summarize price [aw=weight] if sample, meanonly
    local mean_price = r(mean)
    assert r(N) == `contributors'
    display as text "Weighted mean using `contributors' listings   " ///
        as result %9.2fc `mean_price'

    * 8. Verify the result, then try your own threshold
    * ------------------------------------------------
    assert missing(expensive) == missing(price)
    assert expensive == 1 if price == `cutoff' & !missing(price)
    display as text "Checks passed for " as result _N as text " listings."
}
frame drop `cars'

* 9. Try the editor without changing these data
* --------------------------------------------
* In a new tab, type summarize price, detial and look at the suggestion.
* Type generate byte paid = cost > 0, press Enter and pause.
* Accept a suggested line with Insert. Use Undo to remove it.
* Run doai side or doai bottom in Stata to choose a panel position.
* Run doai float for a separate window and doai dock to bring it back.

* 10. Move from one file to a whole project
* ----------------------------------------
* Run these commands one at a time in Stata with your own folder names.
* doai check using "analysis.do"
* doai scan using "scripts", saving("review.csv")
* return list
* Choose a new CSV name each time. Scanning does not run the scripts.
* See h doai##scan for checksum and dictionary examples.

* Optional coding agent
* Select the line defining expensive and type doai agent in Stata.
* Ask "How would I keep unknown prices out of both groups?"
* Review the outgoing text before choosing Send. Use toy data to learn.
* Close DoAI with doai stop when you finish.
