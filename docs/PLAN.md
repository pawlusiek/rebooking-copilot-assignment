# Build plan and decision log

A short record of how the work was scoped and sequenced. [DESIGN.md](../DESIGN.md) is the primary
document; this file only explains the order of the work and the decisions that shaped it.
[architecture.html](architecture.html) is an interactive view of the architecture and a decision simulator.

## 1. Scope

| Area | In | Out (described in DESIGN.md) |
|---|---|---|
| Decision | match offers, net saving after the existing ticket's change fee, inconvenience model with hard limits and penalties, fare-condition flags, confidence, automation eligibility | LLM advisory step, learning the weights from human decisions |
| Money | all amounts in the currency the traveller paid in; one labelled stub exchange rate; missing rate goes to review | real exchange rates, voucher value, who pays, card FX |
| Input | the two fixture files, streamed | live fare sources, search budget and refresh cadence |
| Output | recommendations only, in full detail (JSON); kept bookings explained in the log | delivery, e-mail digests, acting on a recommendation |
| Interfaces | CLI, thin stateless REST adapter, Postman collection | monitoring registry, scheduler, agencies as tenants, authentication |
| Bookings | single-segment | multi-segment (routed to review) |

## 2. Decisions that shaped the model

1. **Deterministic core, no model in the prototype.** Money must be reproducible. A model, if added, may
   only choose among offers that already qualify and only be more cautious than the code.
2. **Everything in the currency the traveller paid in.** Only the offer price is converted.
3. **Net saving** = (old price - new price) x passengers - the old ticket's change fee x passengers.
   The offer's own fee only raises a warning. The fee used is shown in every result.
4. **Required saving is not a fixed number.** It is 5% of the fare paid plus a percentage penalty for each
   inconvenience (earlier or later departure, later arrival, next-day arrival, night travel, extra stop,
   different carrier). Hard limits reject an offer whatever it saves. A fixed threshold was tried and
   rejected: it cannot tell a harmless change from a large one.
5. **Penalties are a percentage of the fare paid, not of the saving**, so a small saving cannot hide a
   large inconvenience.
6. **Fare-condition losses are not priced.** Losing cabin class, baggage or refundability routes the case
   to a human (`NEEDS_REVIEW`).
7. **Automatic action is a narrow flag, not a feature.** `autoEligible` is true only when nothing but the
   price changes, there is no currency conversion and the fare is below a limit. The prototype never acts, and for a
   non-refundable ticket the flag rests on the unconfirmed full-credit assumption (decision 9).
8. **Recommendations only in the result.** Bookings we leave alone appear only in the log with the reason
   each offer was dropped (`--all` or `?all=true` includes them).
9. **One open assumption matters most:** that the airline credits the whole value of a non-refundable old
   ticket toward the new one. A follow-up question was sent; see DESIGN.md section 5.

## 3. Order of work

| Step | What | Result |
|---|---|---|
| 0 | Reading the task, scope, questions to the business, answers | decisions above |
| 1 | Skeleton, build, architecture test, domain model and ports | dependency rule enforced from the start |
| 2 | Rules in isolation: JSON sources, currency, matching, inconvenience and flags, savings | each one tested on its own |
| 3 | Engine, orchestration, CLI | the five fixture bookings give the expected results |
| 4 | Scale: streaming input and output, indexed matching, synthetic data generator | 100,000 bookings in about 20 s |
| 5 | REST adapter and Postman collection | the same behaviour, shown over HTTP |
| 6 | DESIGN.md, README, consistency review, run from a clean copy | documents match the code |

### Time log (measured)

The three-hour box was timed with a countdown from 10:56 (end 13:56) and reminders at fixed marks.
The clock times below are read from the timestamps of the working session and rounded to the
minute; the phases overlapped in places (the assistant worked in parallel while questions were
answered), so treat the split as approximate.

| Clock | Minutes | What | Step |
|---|---|---|---|
| 10:56 - 11:06 | 10 | Read the assignment, lists of functional and non-functional requirements | 0 |
| 11:06 - 11:35 | 29 | Scope (build, mock, skip, each with a reason), stack, questions to the business, the e-mail (sent 11:35) | 0 |
| 11:35 - 12:07 | 32 | While waiting: decisions, open points; the business answered about 11:59. Inconvenience model (threshold from inconveniences, 5% of the fare paid), worked on fixture bookings, position on automatic action | 0 |
| 12:07 - 12:33 | 26 | Core and CLI built test-first in layers (model, rules, engine, adapters), then the larger synthetic data set, which exposed the memory and linear-scan problems that were fixed | 1 - 4 |
| 12:33 - 12:48 | 15 | DESIGN.md and README first drafts, consistency review against the code, run from a clean copy | 6 |
| 12:48 - 13:04 | 16 | REST adapter and Postman collection; search-pressure and recommendation shelf-life sections; the LLM placement and prompts; the follow-up question on non-refundable tickets (sent 13:03) | 5, 6 |
| 13:04 - 13:16 | 12 | Repository (git, seven logical commits), PLAN and architecture page moved to docs and translated, checks for secrets | 6 |
| 13:16 - 13:41 | 25 | Final pass: run instructions, one request per Postman item described in the README, `GET /recommendations/{pnr}`, explanation of confidence, an independent review of the whole submission against the assignment text by a separate agent that had no other context | 6 |
| 13:41 - 13:56 | 15 | Fix what the independent review found, last check, buffer | 6 |

Roughly: 1 h 11 min on understanding, scope and questions (10:56 - 12:07), 26 min on building the
core, CLI and the scale fixes, 31 min on the documents, the REST demo and the LLM design, and the
last 52 min on the repository, the final pass and the review. The LLM step is not built: its
placement, prompts, validator and evaluation are designed in DESIGN.md, and that design time is
inside the 31 min above.

## 4. The five fixture bookings as golden tests

| Booking | Result | Why |
|---|---|---|
| QX7T2A | `REBOOK`, automatic-eligible | same flight and fare for 180 USD less; net 80 USD after the 100 USD fee against 24 required |
| LM9P4C | `DO_NOT_REBOOK` | 60 USD saved for two passengers does not cover a 150 USD fee, on a worse fare |
| RT5K8B | `REBOOK`, not automatic | USD offer converted to EUR at the stub rate; net 255.56 EUR; flagged as an estimate |
| ZC3N1D | `NEEDS_REVIEW` | profitable (140 USD) but loses refundability |
| HB6W9E | `DO_NOT_REBOOK` | the 60 USD saving does not cover the 150 USD fee; the cheaper F9 flight departs 14 h 35 min later (hard limit) |

## 5. What would be cut first if time ran out

The REST adapter, then a separate golden-test pass, then rarely used flags. The core, its tests and
DESIGN.md were not to be cut.
