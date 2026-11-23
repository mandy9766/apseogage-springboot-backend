# Seed 2.1.0 independent hand-check

All labels and identifiers are synthetic. Amounts are KRW. The examples below are checked against the generated input records.

The source period is 2024-09-01 through 2026-08-31. Later card payment, tax notice, insurance, and loan installments are contractual or synthetic scheduled evidence, not observed transactions.

## Sales day: Saturday 2025-07-12

The order basket has 139 tickets: 35 card, 34 easy pay, 35 delivery, and 35 cash. Card gross/net is 254,700; easy pay is 227,200; delivery gross is 257,100 with one 6,500 refund, leaving 250,600; cash is 228,000. Gross is 967,000 and net is **960,500** (967,000 − 6,500). The cash deposit is the cash channel's 228,000, not the full daily revenue. This is a summer weekend rather than the Monday closure. Nearby July Saturdays have 143, 139, 153, and 149 orders on the 5th, 12th, 19th, and 26th, showing modest day-to-day variation with the same weekday and seasonal factor.

## Card settlement: week 2025-07-07 to 2025-07-13

The card settlement groups customer CARD and EASY_PAY net sales for this week: 2,404,700. The synthetic 22 basis point fee is rounded half-up to 5,290. Thus 2,404,700 − 5,290 = **2,399,410**, deposited in the operating account on 2025-07-16 (`tx-stl-card-2025-07-07`). This customer payment settlement is unrelated to the proprietor's held cards.

## Proprietor materials card: bill closed 2025-07-25

The four restocks are on July 3, 10, 17, and 24. Syrup is 171,000 + 171,000 + 171,000 + 114,000 = 627,000; milk is 866,400 × 4 = 3,465,600; beans are 480,000 + 360,000 × 3 = 1,560,000; packaging is 128,000 + 96,000 × 3 = 416,000. The bill is **6,068,600**. It is paid from the operating account on 2025-08-12 (`tx-hcb-materials-2025-07-25`) for exactly 6,068,600. There is no extra bank withdrawal for each card swipe. The 2026-08-25 bill remains unpaid at the observation cutoff and August 26–31 approved card purchases remain unbilled. Cancelled card purchases never enter a bill.

## July 2025 close and loan liability

The operating account opens July at 19,827,600. Actual July deposits total 22,051,690 and actual withdrawals total 18,349,800, so 19,827,600 + 22,051,690 − 18,349,800 = **23,529,490**. Internal transfer and proprietor draw are cash movement, not operating expenses. The July loan payment contains 526,608 of principal plus 123,392 of interest = 650,000. The prior loan principal of 30,847,942 less 526,608 leaves **30,321,334**. The principal portion reduces a liability; it is not an operating expense.

Ingredient orders replenish inventory in package sizes with buffer stock. Card purchases are not the same as daily ingredient consumption, so exact daily gross margin cannot be inferred from these purchases alone. Synthetic tax notice amounts are fixture cash schedules, not amounts computed from tax law.
