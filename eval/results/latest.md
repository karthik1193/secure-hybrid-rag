## Retrieval eval, 18 questions, k=5

Run 2026-12-07 23:39. 6 paraphrase, 6 exact, 6 mixed.

| Mode | Recall@5 | MRR | MRR paraphrase | MRR exact | MRR mixed | Median latency |
|---|---|---|---|---|---|---|
| vector | 1.00 | 0.824 | 0.833 | 0.722 | 0.917 | 56 ms |
| keyword | 0.39 | 0.389 | 0.000 | 0.833 | 0.333 | 2 ms |
| hybrid (RRF) | 1.00 | 0.889 | 0.833 | 0.917 | 0.917 | 49 ms |
| hybrid + rerank | 0.94 | 0.907 | 0.722 | 1.000 | 1.000 | 1830 ms |

Rank of the first relevant chunk per question (- = not in top k):

| Question | Type | vector | keyword | hybrid (RRF) | hybrid + rerank |
|---|---|---|---|---|---|
| p1: How much vacation do I get each year? | paraphrase | 1 | - | 1 | 1 |
| p2: How long can new mothers and fathers stay home after a baby arrives? | paraphrase | 2 | - | 2 | 1 |
| p3: What happens to someone who keeps getting poor reviews? | paraphrase | 1 | - | 1 | - |
| p4: How much money did the company bring in last quarter? | paraphrase | 2 | - | 2 | 3 |
| p5: What do we do if the main database goes down? | paraphrase | 1 | - | 1 | 1 |
| p6: How long can the business keep going with the cash it has? | paraphrase | 1 | - | 1 | 1 |
| e1: BG-ALPHA | exact | 1 | 1 | 1 | 1 |
| e2: Project Juniper purchase price | exact | 1 | 1 | 1 | 1 |
| e3: PeopleHub portal | exact | 2 | 1 | 1 | 1 |
| e4: Atlas 5.4 regression suite 1,840 tests | exact | 2 | - | 2 | 1 |
| e5: merit budget | exact | 1 | 1 | 1 | 1 |
| e6: inc-date-shortname | exact | 3 | 1 | 1 | 1 |
| m1: How often do the payment API secrets get rotated? | mixed | 1 | - | 1 | 1 |
| m2: How big is the home office budget for each employee? | mixed | 1 | - | 1 | 1 |
| m3: When are final performance ratings shared with employees? | mixed | 1 | 1 | 1 | 1 |
| m4: Which browsers is the dashboard editor tested on? | mixed | 1 | - | 1 | 1 |
| m5: What is the salary range for an L5 engineer? | mixed | 1 | 1 | 1 | 1 |
| m6: What are the main risks of acquiring Lumen Metrics? | mixed | 2 | - | 2 | 1 |
