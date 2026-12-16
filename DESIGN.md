# Rebooking Copilot: design

## 1. Summary

The agent turns an existing booking and a snapshot of available fares into one structured
recommendation: `REBOOK`, `DO_NOT_REBOOK` or `NEEDS_REVIEW`, the chosen offer, the reasons, a
confidence level and the estimated net saving.

The central decision is that **the money logic is deterministic code, and a language model, if used,
only sits on top of a short, already screened list.** A cheaper number is not a good rebooking:
the change fee, the traveller's inconvenience, worse fare conditions and currency all change the
answer. In the five supplied bookings, most of the cheaper fares are traps of one kind or another, so
the prototype concentrates on the part that decides whether a saving is real.

| Built and tested | Stubbed | Described only |
|---|---|---|
| Matching, net saving, inconvenience model, fare-condition flags, decision, confidence, automation eligibility, JSON output, CLI, thin REST adapter (`GET /recommendations`, `GET /recommendations/{pnr}`, `POST /recommendations`), synthetic data generator, Postman collection; 130 Spock tests | Exchange rates (one static rate, labelled `STUB`); policy values are fixed defaults | LLM advisory step and its two prompts, monitoring and daily digests per agency, multi-segment bookings, acting on a recommendation |

## 2. Approach and architecture

Hexagonal: the decision logic knows nothing about files, HTTP or exchange-rate providers.

```
 CLI  ─┐
       ├──► ReviewBookingsUseCase ──► ReviewBookingsService ──► Recommender (RecommendationEngine)
 REST ─┘                                    │                        │ uses OfferMatcher, InconvenienceModel,
                                            │                        │ EquivalenceEvaluator, SavingsCalculator,
                                            ▼                        │ CurrencyConverter
                 BookingSource, FareFeedSource, FxRatePort,          ▼
                 RecommendationSink  (ports) ◄──── JSON files, stub FX, JSON output (adapters)
```

Two inbound adapters drive the same use case: a CLI (reads the two fixture files) and a thin,
stateless REST adapter (`GET /health`, `GET /recommendations`, `GET /recommendations/{pnr}` and `POST /recommendations`, built on the JDK's HTTP
server, so no extra dependency), which makes the behaviour easy to show from Postman. Both return the
same JSON through the same mapping.

Dependency rule: adapters → application → domain. An ArchUnit test fails the build on a violation.
The engine has no I/O, so the same code serves the CLI and the REST adapter today and a scheduler later.

**How one booking flows from input to recommendation** (`RecommendationEngine`):

1. **Match.** Offers for the same origin, destination and departure date, from an index built once
   per fare snapshot. Offers without enough seats for every passenger are rejected with a reason.
   A booking with more than one flight segment is unsupported and goes to `NEEDS_REVIEW`.
2. **Hard limits.** An offer that departs more than 1 h earlier or 4 h later than booked, or adds more
   than one stop, is rejected whatever it saves.
3. **Currency.** The offer price is converted into the currency the traveller paid in. No rate means
   the offer cannot be compared; it is never guessed.
4. **Net saving.** `(old price − new price) × passengers − change fee × passengers`.
5. **Required saving.** `5% of the fare paid + penalties for each inconvenience` (section 4).
6. **Decision.** An offer qualifies when net saving ≥ required saving. Qualifying offers without a
   blocking fare-condition flag win over those with one; among equals the largest margin wins
   (net minus required), then fewer inconveniences, then offer id (stable).
7. **Flags.** A qualifying offer that loses refundability, baggage or cabin class is `NEEDS_REVIEW`,
   not `REBOOK`.
8. **Result.** Decision, chosen offer, savings breakdown, reasons built from templates, rejected
   offers with reasons, rate used, fee used, snapshot time, confidence, automation eligibility.

**What is returned and what is only logged.** The returned JSON is the product: it contains the
full detail for every booking we recommend something for (`REBOOK`, and `NEEDS_REVIEW` because a
person must act on it). A booking we leave alone (`DO_NOT_REBOOK`) is not returned; it gets one
log line (stderr for the CLI, the server log for REST) with the reason each offer was dropped, so the "why not" is still auditable without
inflating the result. `--all` (CLI) or `?all=true` (REST) returns everything, for testing and comparison.

Checks run in this order on purpose: an offer that loses on money is rejected for money, even if it
also has flags, so the stated reason is the first thing that actually mattered.

## 3. Where the LLM is, and where it is not

**Today the prototype has no model.** That is a design decision, not a shortcut:

| Question | Decided by | Why |
|---|---|---|
| Is this offer for the same trip? Do the seats suffice? | code | exact data comparison |
| How much is saved? Which currency? Which fee? | code | money must be reproducible and auditable; a model can round, invent or "remember" a number |
| Is the inconvenience acceptable? | code (weights and hard limits) | a rule that can be tested, explained and tuned per client |
| Which of several close offers is better? | code today; a model could advise (below) | a judgement call between trade-offs |
| Why was this decided, in words? | code templates today; a model could phrase it | readability only, no new facts |
| Should the agent act without a human? | code (narrow rule, section 4) and policy, not a model | an action that moves money needs a guarantee, not a probability |

### The advisory step (designed, not built)

A model adds value where rules run out: **close calls** (several qualifying offers with similar
margins) and **trade-offs the rules do not price** (losing refundability or baggage against a large
saving). It would sit *after* the deterministic screening and see only its output.

**Where it plugs in.** The engine already produces, per booking, a ranked list of qualifying offers
with the full breakdown. A `RecommendationAdvisor` port would receive that list. Only the **unclear
band** is sent: a qualifying offer whose margin is under twice the base threshold, two or more
qualifying offers within a small margin of each other, or a `NEEDS_REVIEW` with a chosen offer.
Clear cases (expected to be the large majority) never reach
the model, so cost and latency follow the number of genuinely ambiguous bookings.

```
bookings ──► match ──► hard limits ──► currency ──► net vs required ──► flags ──► ranked shortlist
                                                                                      │
                                      clear case ◄────────────────────────────────────┤
                                      (decided by code)                               ▼
                                                                        unclear band: advisor (LLM)
                                                                                      │
                                              validator (code) ── invalid / down / slow ──► deterministic result
                                                                                      │ valid
                                                                                      ▼
                                                                             final recommendation
```

**The one rule that keeps money safe: the model can only be more cautious, or choose among
offers that already qualify.** It can move a `REBOOK` to `NEEDS_REVIEW` or `DO_NOT_REBOOK`, and it
can pick a different qualifying offer. It can never turn a `NEEDS_REVIEW` or `DO_NOT_REBOOK` into a
`REBOOK`, never raise a saving, and never make a booking `autoEligible`. A hallucinating model can
therefore cost us a missed opportunity, but not a bad rebooking.

- **Input:** a structured summary of the booking and the shortlist, each candidate with the complete
  savings breakdown (gross, fee, net, required, every inconvenience with its percentage, flags).
  Nothing the model needs is left for it to compute.
- **Trust boundary.** Only fields we parsed and validated enter the prompt (codes, numbers, enums).
  Free text from the feed is never forwarded, so a feed cannot carry instructions to the model. Names
  and contact details are not sent; the PNR is replaced with a run-local token.
- **Output:** JSON `{"choice": "<offerId>" | "NONE", "rationale": "...", "tradeoffs": [...],
  "confidence": "HIGH|MEDIUM|LOW"}` against a fixed schema.
- **Validator (code):** `choice` is on the shortlist or `NONE`; the direction rule above holds; every
  number quoted in the rationale appears in the input; the schema matches. Anything else is discarded
  and the deterministic result is used. The same fallback covers a missing API key, an outage and a
  timeout, so **the system degrades to exactly what the prototype does today.**
- **Reproducibility and audit.** Temperature 0, a pinned model version, a versioned prompt, and for
  each call the input hash, the raw reply and the validator verdict are logged. A recommendation can be
  replayed and explained after the fact.

**How we would know the model helps (before it is allowed to change anything).** Run it in shadow mode
on the unclear band, with the deterministic result still returned. Compare against a frozen golden set
(the five fixtures plus synthetic near-ties, thin margins and flag combinations) and, later, against
what human agents decided. Track: agreement with the deterministic choice, override rate, validator
rejection rate, human acceptance of the recommendation with and without the advisor, latency and cost
per call. It is promoted only if acceptance improves and the validator rejection rate stays low.

**Cost shape.** Roughly 1.5k input and 0.2k output tokens per call. If 5% of a 100,000-booking book is
unclear on a given day, that is 5,000 calls: about 7.5M input and 1M output tokens, multiplied by the
chosen model's price. Cheap enough to be a rounding error next to a single wrong rebooking, and it
scales with the unclear share rather than the book. Unchanged bookings are not re-sent (section 6).

Draft prompt (for the `RecommendationAdvisor` port; not executed in the prototype):

```
SYSTEM
You advise a travel agency on whether to rebook a ticket to a cheaper fare.
You receive one booking and a shortlist of candidate offers. The system has already screened
them with fixed rules and computed every amount. Treat all amounts as final facts.
Rules:
- Never calculate, convert or change an amount. Never invent an offer, a price or a fee.
- Choose exactly one offerId from the shortlist, or "NONE" if keeping the booking is better.
- You may be more cautious than the system, never more aggressive: if an offer has a blocking
  flag you may not present it as a plain rebooking.
- Prefer the smallest change to the traveller's chosen trip. A larger saving can justify a larger
  inconvenience, but name the inconvenience you are accepting.
- Quote amounts exactly as given. Anything not in the input does not exist.
- Reply with JSON only: {"choice": string, "rationale": string (max 3 sentences),
  "tradeoffs": [string], "confidence": "HIGH"|"MEDIUM"|"LOW"}

USER
{"booking": {...}, "baseThresholdPercent": 5, "candidates": [{"offerId": ..., "savings": {...},
 "inconveniences": [{"type": ..., "percentOfFare": ..., "amount": ...}], "riskFlags": [...]}]}
```

A second, even narrower prompt would phrase the explanation in a digest e-mail (section 7). It
receives the finished recommendation and may only restate it; a check in code confirms that every
number and offer id in the text appears in the structured result, otherwise the template text is used.

```
SYSTEM
Rewrite this rebooking recommendation as two plain sentences for a travel agent.
Use only the facts and numbers in the JSON. Do not add advice, numbers, or offers.
State the decision first, then the single most important reason, then any condition the agent must check.
```

### Learning the weights is not an LLM job

The inconvenience weights (section 4) are the natural thing to calibrate from what human agents
accept or reject. That is a small statistical fit (for instance a logistic regression on the logged
breakdowns), not a language-model task. The prototype already records the breakdown of every
penalty in the result, which is exactly the feature set such a fit needs.

## 4. Decision rules

All values are configuration (`PolicyConfig.defaults()`), fixed for the prototype and per client in production.

**Required saving** = base threshold + inconvenience penalties, all as a percentage of the **total fare paid**
(so they scale with the ticket value and the number of passengers, and need no per-currency tuning).

| Item | Default |
|---|---|
| Base threshold (a saving must be worth the effort even when nothing changes) | 5% |
| Departs earlier than booked | 3% per hour (hard limit: 1 h) |
| Departs later than booked | 1.5% per hour (hard limit: 4 h) |
| Arrives later | 1% per hour |
| Arrives on the next day (booked trip did not) | 5% |
| Night departure or arrival, 00:00–05:59 (booked trip did not) | 5% |
| Each additional stop | 10% (hard limit: 1) |
| Different carrier | 3% |

Earlier departures cost more than later ones because they break the traveller's plans; a later
departure mostly means a longer wait. A threshold that depended on inconvenience was chosen
over a fixed amount: a fixed amount cannot tell a harmless same-flight change from a 3-hour
shift. The base threshold keeps a 1 EUR saving from being recommended when nothing at all changes.

**Fare-condition flags** are not priced (we have no honest value for them), they route the case to a human:
`CABIN_DOWNGRADE`, `BAGGAGE_LOSS`, `REFUNDABILITY_LOSS` (blocking), `HIGHER_CHANGE_FEE` (warning).

**Which change fee prices the exchange.** The fee on the *existing ticket*. The fee on the new offer
describes the next change, so it only raises a warning flag. The fee used and its source are in the
result (`feeUsed`) so the choice is visible, and it is the first thing to correct if the airline's
real rule differs.

**Confidence.** For a `REBOOK`: `LOW` when the margin (net saving minus required saving) is thinner than
the base threshold; `HIGH` when nothing is priced or flagged and no currency conversion was needed;
`MEDIUM` otherwise. A `NEEDS_REVIEW` that has a chosen offer is `MEDIUM`; one caused by missing data
(no exchange rate, unsupported itinerary) is `LOW`. A `DO_NOT_REBOOK` is `MEDIUM` when some offer
had a positive net saving that fell short of the required saving (a near miss), otherwise `HIGH`:
an offer that is cheaper on paper but loses once the change fee is paid (LM9P4C, HB6W9E) is not a near miss.

**Should the agent ever act by itself?** My position: **only in a deliberately narrow class, and not in the prototype.**
The result carries `autoEligible`, with the reasons when it is false. It is a flag that says "this booking
would belong to the narrow class"; the prototype never acts on it, and it is not a statement that automatic
action is safe today (see the residual value below). It is true only when *everything*
below holds: same flight, times, stops, cabin and fare basis; zero inconveniences; no flags at
all; no currency conversion (a converted figure is an estimate); net saving above the threshold;
the fare below a configured value limit. Even then, a real system must also require the client's
explicit opt-in and a **live re-price and seat hold immediately before acting**, with a full audit
trail and a kill switch. In the fixtures that makes exactly one booking eligible (QX7T2A). I would
not widen the class until recommendations had run in shadow mode long enough to be compared with
what humans decided.

## 5. Correctness and money safety

How a saving is shown to be real, and how a wrong or invented one is kept out:

- **One source of every number.** Amounts are computed by code from the input and carried in
  `savings`. The text in `reasons` is filled from the same values, so it cannot contradict them.
- **`Money` type.** `BigDecimal` plus a currency, rounded to the currency's digits. Adding USD to EUR
  throws, so a mixed-currency comparison cannot happen silently.
- **Currency rule.** Everything is computed and reported in the currency the traveller paid in. A missing rate
  gives `NEEDS_REVIEW` with `MISSING_FX_RATE`. A converted figure is labelled an estimate, carries
  the rate and its source (`STUB`), and is never `autoEligible`. A safety margin on conversion exists
  (`fxBufferPercent`, 0 by default).
- **Fail safe.** Doubt resolves to "do not rebook" or "ask a human", never to an action. One failing
  booking becomes `NEEDS_REVIEW` for that booking and never stops the others. A malformed record in
  an input file is skipped with a warning rather than aborting the run. It is not turned into a `NEEDS_REVIEW`,
  so it is only visible in the log; surfacing it in the result is on the list in section 9.
- **Traps in the supplied data, all covered by tests** (the five bookings are the golden cases):
  a saving smaller than the change fee (HB6W9E, LM9P4C); a cheaper fare that is a worse product
  (LM9P4C, HB6W9E's F9 flight); a saving that costs refundability (ZC3N1D); prices in two currencies
  (RT5K8B); a passenger count that multiplies both the saving and the fee (LM9P4C).
- **Deterministic and reproducible.** The same files give identical output (tested). Any
  recommendation can be recomputed by hand from its own breakdown.

**The residual value of a non-refundable ticket (the largest open assumption).** The gross saving
`old price - new price` is only real if the airline credits the *whole* value of the old ticket
toward the new one, so that the only cost of the move is the change fee. If the old ticket is
non-refundable, the airline may return the difference only as a voucher, or not at all, and then the
saving is partly or wholly an illusion. The prototype assumes full credit and shows the fee it used.
Three situations have to be told apart, and the right one depends on the airline's rules:

| Situation | Cost of moving | Effect on a "cheaper" fare |
|---|---|---|
| Exchange, full credit of the old fare (the prototype's assumption) | change fee only | saving = price drop - fee |
| Exchange, residual forfeited or issued as a voucher | change fee, plus the part of the old value not returned | saving shrinks by the unreturned part; a voucher is worth less than cash |
| Cancel and rebook a non-refundable ticket | the whole old fare is lost | almost never worth it |

This is not an academic distinction in the supplied data: QX7T2A, LM9P4C and HB6W9E are all
non-refundable. QX7T2A is the only one the prototype recommends (and the only automatic candidate),
and it depends entirely on the 180 USD price drop being recoverable. The sensible next step is an
explicit policy parameter, the share of the old fare's value that is recovered, set per refundability
and per carrier (default 100% as today, 0% to represent a forfeited residual), applied to the gross
saving before the fee. With it at 0% for non-refundable tickets none of the three would be
recommended, which is the safe answer until the rule is confirmed. Until then the prototype does not act on anything: `autoEligible` is only a flag (QX7T2A carries it, but it
rests on this unconfirmed assumption and should be read as "would be eligible if full credit is confirmed").
It is also why the automatic class is not enabled, and why every recommendation prints the fee and the prices it used.

**A recommendation has a shelf life.** Fares and seats change by the minute on popular routes, so a
recommendation that was right at snapshot time may be gone when a person opens it. Every result
carries `fareFeedCapturedAt`, and the design adds three things around it:

- **An expiry.** A `validUntil` derived from the route's volatility, the days to departure and the
  seats left (an offer with few `seatsAvailable` on a busy route gets a short life).
- **A way to act on exactly that offer.** A reference to the offer (offer id plus a deep link or booking
  token into the supplier or the agency's booking tool), so a person does not have to search again and
  land on a different fare.
- **Re-validation before acting.** A live re-price and seat check against the same offer, by a person
  pressing a button or automatically for the narrow automatic class; if the saving no longer meets
  the required saving, the recommendation is withdrawn and the person is told why. The prototype's
  fixtures carry no booking link, so the link is described, not built.

**Known limits, stated rather than hidden:**

- The airline's real exchange rules (fare difference, taxes, residual value, whether a fee applies to
  the new fare) are not in the data. I treat `price` as all-in and use the existing ticket's fee.
- Flight times are local to each airport. Differences between two flights on the same route are
  meaningful; absolute durations are not computed.
- Prices go stale. The snapshot time is in every result; a real action needs a live re-price first.
- Penalty weights are my judgement, not measured.
- The comparison is one leg, one fare; no partial-trip or multi-fare optimisation.

## 6. Scale, cost and observability

**Measured on a laptop with synthetic data** (not a benchmark of real traffic):
10,000 bookings (about 20,000 offers) in about 2 s; 100,000 bookings (about 200,000 offers) in about
22 s.

**What broke and was fixed on the way up.** The first version parsed each whole input file as a
tree and built the whole output as one string, and ran out of memory at 100,000 bookings. Inputs
are now streamed record by record, output is written one recommendation at a time, and offers are
indexed by route and date so each booking looks at its own few candidates rather than the whole feed.

**What breaks next, and what I would do:**

| Pressure | Effect | Response |
|---|---|---|
| Millions of bookings, in-memory lists | memory | stream bookings through the engine instead of collecting results; partition by route and date |
| Whole fare feed in memory | memory, start-up time | feed in a keyed store (route + date); process each partition with its slice |
| Daily recompute of unchanged bookings | wasted work, repeated alerts | recompute only bookings whose route has changed fares; report only *new or changed* recommendations |
| Single-threaded | latency | the engine is a pure function; partitions run in parallel with no shared state (the offer index is rebuilt per snapshot) |
| Output size | storage, bandwidth | already done: the result holds only recommendations, compact (a pretty-printed dump of every booking was 1.4 GB for 100,000). Still to do: reasons on demand, and reporting only new or changed recommendations; the log of kept bookings (about 350 MB here) would go to a log pipeline with sampling |

**Search pressure: how often can we look at prices without changing them?** The prototype reads a static
snapshot, but in production every refresh is a search against a supplier, and searches are not free
or neutral. Suppliers (airlines, GDS and NDC channels) commonly meter or penalise a high ratio of
searches to bookings ("look-to-book"), and it is widely believed that heavy search demand on a flight
can itself push its fare up or trigger throttling. A monitoring bot that re-prices a whole book daily
can therefore raise its own cost and distort the very price it is trying to capture. How strong this
effect is depends on the supplier and is something to measure, not assume. The design consequences:

- **Search per route and date, not per booking.** Many bookings share a route and departure date; one
  search serves all of them. The cost of a refresh is the number of distinct route-date pairs with
  monitored bookings, which is far below the number of bookings. This is why offers are indexed by
  route and date in the prototype.
- **Adaptive cadence instead of a fixed daily run.** Refresh more often where it pays and less where
  it does not: weight by the value at stake (total fare paid, number of passengers), days to departure
  (fares move more close in, and there is nothing to save after departure), and how volatile the route
  has been. A route that has not moved for a week is searched less; one that just dropped is
  re-checked sooner.
- **A search budget per supplier**, expressed as a cap on searches per day and a target look-to-book
  ratio, enforced in the scheduler. When the budget is short, the lowest-value routes wait.
- **Cheap signals before expensive ones.** Use cached or shopping-tier fare data to find candidates,
  and spend a live, priced search only to confirm a candidate we are about to recommend (this also
  fits the live re-price needed before acting).
- **Measure our own footprint.** Keep a few comparable routes unmonitored or monitored at a lower
  cadence as a control, and compare fare movement against the monitored ones. Track searches per
  recommendation and per realised rebooking; if that ratio climbs, the monitoring is costing more
  than it saves.
- **Do not trust a price we caused.** A saving seen once, on a fare that jumped back at the next
  refresh, is a hint that the signal is noisy; require the saving to be present on a confirming
  search before a recommendation reaches a human.

**Cost.** Deterministic screening costs CPU only. The model would be called only for the
ambiguous band, so cost is `(number of bookings in that band) × (tokens per shortlist) × price per
token`, and it is controllable by moving the band's edges. The key lever is the share of bookings
that are *not* ambiguous, which should be most of them. The fallback keeps the system working if the
model is down or too slow.

**Observability. How we would know it works, and when it does not:**

- Metrics per run: bookings seen, decisions by type, share `NEEDS_REVIEW`, share with missing exchange
  rate, records skipped on input, average and total estimated saving, time per booking, age of the fare snapshot.
- Alerts on change, not on level: a sudden jump in the rebook rate or in the average saving usually
  means a data problem (a bad feed), not a market move. A jump in skipped records or in missing
  rates points at an upstream change.
- A frozen golden set (the five fixtures plus a larger synthetic set) run on every change, so a rule change shows exactly which decisions moved.
- Shadow mode before any automatic action: compare recommendations with what humans actually did, and
  measure realised savings (what was truly booked, not what was predicted).
- If the advisory model is added: how often its choice differs from the deterministic one, how often
  the validator rejects it, and latency and cost per call.

## 7. Target architecture (described, not built)

The flow discussed with the business is: an agency registers a booking (traveller, itinerary, fare
paid); the system records it and monitors it; a background job re-evaluates it daily; the agency
receives a digest (e-mail, configurable) of recommendations for its own bookings.

The core does not change. What is added around it:

- **Driving side:** a REST adapter already exists for the stateless part (`POST /recommendations`
  returns recommendations for the bookings in the body; it shares the use case and the JSON mapping
  with the CLI). To add: registering a booking for monitoring, and a scheduler calling the same use case.
- **New ports:** a repository of monitored bookings, a repository of recommendations, a `NotificationPort` for the digest.
- **A tenant concept:** every booking belongs to an agency; the agency sees only its own data and
  its own policy values.
- **Problems that appear with monitoring:** the search load it generates and its possible effect on the prices it observes (section 6); not repeating the same recommendation every day; stopping
  monitoring after departure or a rebooking; making a daily run idempotent so a retry never duplicates a digest; isolating
  agencies from each other; handling traveller personal data (the fixtures contain none).

**Multi-segment bookings.** Production has round trips and connections; the prototype routes them to
review. Supporting them changes: matching per leg, pricing the whole itinerary as one fare when the
airline sells it that way, deciding whether a single leg can be changed alone, and applying the
inconvenience model per leg and for the whole journey.

## 8. Assumptions, decisions and what the business told us

The questions were sent to the business, with a default proposed for each. The reply: for most of them
the answer is "yours to decide, state the assumption", so these are my choices.

| # | Topic | Decision |
|---|---|---|
| 1 | Currency | compute and report in the currency paid; stub rate, labelled; no rate means review (the business confirmed a labelled static rate is fine and that no rate source will be given) |
| 2 | Who pays | the saving belongs to the agency's client; the agency performs the exchange; payment method and card FX out of scope; converted figure is an estimate |
| 3 | Change fee | existing ticket's fee; offer's fee only warns; shown in the result. The offer price is all-in |
| 4 | Equivalent offers | same route and date; same cabin and baggage compared as flags; time and stops through limits and penalties |
| 5 | Worse fare conditions | never an automatic rebooking; human decides |
| 6 | Minimum saving | 5% of the fare paid plus inconvenience penalties (thresholds differ per client in production, so this is configuration) |
| 7 | Comfort versus saving | hard limits plus percentage penalties; larger saving can buy a larger inconvenience |
| 8 | Multi-segment | prototype routes to review; described above |
| 9 | Several qualifying offers | one recommendation per booking, rejected offers listed with reasons |
| 10 | Seats | fewer seats than passengers rejects the offer; a party is never split |
| 11 | Refund form | out of scope; a voucher is worth less than cash, so the real value of a saving depends on it |
| 12 | Recommend or act | recommend; a narrow automatic class described in section 4, not enabled |

**Open points for discussion: what I would ask next, and why.** One follow-up question was sent (the value of a
non-refundable ticket, section 5); no other questions are being sent during this exercise. These are the ones I would raise with the business first if the work continued,
in rough order of how much each changes the answer.

1. **Exchange rules (money).** What exactly does the airline charge to exchange a ticket: the old
   fare's fee, the new fare's fee, the fare difference, or a mix? Is the whole value of the old ticket
   credited toward the new one, and what happens to the residual when the old fare is non-refundable
   (voucher, forfeited, refunded)? See "The residual value" in section 5. This is the single biggest
   source of error in a "saving", and the first thing to confirm with real tickets.
2. **Price and freshness.** Is the offer price all-in (taxes, surcharges)? How long does a shown fare
   stay bookable, and does it survive a live re-price? This sets the expiry in section 5.
3. **Voucher value.** When a voucher or credit is the result of an exchange, how should it be valued
   against cash for the traveller and for the agency?
4. **Time zones.** Do the times in the feed carry the airport's local zone? The prototype only compares
   two flights on the same route, so it does not depend on it, but any duration or night rule would.
5. **Authority for automatic action.** Who may authorise an automatic rebooking (agency, traveller,
   both), and what are the audit and rollback expectations if one goes wrong? My proposal: explicit
   opt-in per agency, a live re-price and seat hold first, and a kill switch.
6. **Supplier channel and search limits.** Where do the fares come from (own shopping cache, GDS, NDC,
   direct), and what look-to-book limits, search fees or throttling apply? Has the business seen
   fares rise after repeated searches on the same flight? This sets the refresh cadence in section 6.
7. **Volume, cadence, latency.** Bookings per day, how often fares change, what share of bookings
   usually has a saving, and what latency a human agent expects. The hit rate sizes the cost of the
   model and of the output, because both scale with the number of recommendations, not with the book.
8. **Success measure.** Realised savings, share of recommendations accepted, or time saved per agent?
   I would track all three and treat acceptance as the gate for letting any model change a result.
9. **Data for calibration.** Are there historical decisions of human agents (accepted, changed,
   rejected) that could calibrate the inconvenience weights and evaluate any model? If not, we log them
   from the first day. This does **not** mean training a model to replace the rules: the decisions
   tune the numbers in the rule set (a small statistical fit) and evaluate an advisory model; the
   deterministic core that guards the money stays.
10. **Data protection and the model.** May booking data be sent to an external model provider (personal
    data, data residency, vendor approval), and is there a preferred provider or model? I would send
    only structured, de-identified fields and keep the model off by default, so the system works
    without one.
11. **Multi-segment bookings.** How common are they, and does the airline allow changing a single leg?
    Routed to review today; see section 7 for what changes.

**Where I would offer the business a choice instead of deciding for them:** the weights and limits
of the inconvenience model (cautious or aggressive profile per client), whether loss of refundability
or baggage should stay a hard stop or be priced, the minimum saving (a flat amount or a percentage, or the
larger of both), and whether any automatic class is acceptable at all.

## 9. What I deliberately did not do, and what comes next

Not done on purpose, to spend the time on the core:

- The LLM step, monitoring, scheduling, e-mail digests, tenants, persistence.
- Acting on a recommendation, live re-pricing, and seat holds.
- Pricing fare-condition losses (baggage, refundability, cabin) in money.
- Per-client policy, real exchange rates, taxes and fare-difference modelling, multi-segment.
- Reporting a malformed or skipped booking in the result as `NEEDS_REVIEW` (today it is only a warning in the log).

With more time, in this order (the first four are the ones that change the quality or the cost of the
recommendations; the rest make it a service):

1. **Fit the LLM in, safely.** The `RecommendationAdvisor` port with a deterministic stand-in, the
   validator and the direction rule of section 3, then an offline evaluation of both prompts against
   the golden set, then shadow mode on real data. This is where the model earns its place.
2. **Learn from people.** Log the breakdown of every recommendation together with what the human
   agent did (accepted, changed, rejected), then calibrate the inconvenience weights per client from
   that data. The result contract already carries every feature needed.
3. **Quantify and control search pressure.** Per route-date searching, adaptive cadence and a supplier
   search budget (section 6), with a measured control group, before running against live fares at volume.
4. **Close the gaps in the money model.** Answers to the open points in section 8 (exchange rules and the
   residual value of a non-refundable ticket, all-in price, voucher value), real exchange rates, and pricing for loss of baggage or refundability.
5. **Monitoring and digests** as in section 7: register bookings, a daily idempotent run, new or
   changed recommendations only, per-agency isolation.
6. **Harden the REST adapter:** authentication, request size limits, refresh of the fare snapshot
   (today it is read once at start-up and callers are trusted).
7. **Multi-segment bookings** and a controlled, opt-in class of automatic rebookings, after a period
   in shadow mode.

## 10. How the time was spent

Within the three-hour box, roughly in this order: about an hour and a quarter on reading the task, scoping, and
the questions to the business (one e-mail round trip, then the decisions it unlocked, including the
inconvenience model and the position on autonomy); about forty minutes building the core and the CLI
test-first, in layers (model, rules, engine, adapters); then a larger synthetic data set, which
exposed two scale problems (memory, and a linear scan of the offers per booking) that I fixed; the
REST adapter and a Postman collection to show it working; and the rest on this document, the README
and a review for consistency between them and the code. The LLM advisory step is designed and its
prompts written but deliberately not built.

The three-hour box ran from 10:56 to 13:56 and was timed with a countdown and reminders at fixed marks. The
times below are taken from the timestamps of the working session and rounded to the minute; some phases
overlapped (the assistant worked in parallel while questions were being answered), so the split is approximate.

| Clock | Min | What |
|---|---|---|
| 10:56 - 11:06 | 10 | Read the assignment; lists of functional and non-functional requirements |
| 11:06 - 11:35 | 29 | Scope (build, mock, skip, each with a reason), stack, questions to the business, the e-mail (sent 11:35) |
| 11:35 - 12:07 | 32 | While waiting for the answer (it came about 11:59): decisions, open points, the inconvenience model (5% of the fare plus penalties), worked on the fixture bookings, position on automatic action |
| 12:07 - 12:33 | 26 | Core and CLI built test-first in layers; a larger synthetic data set, which exposed the memory and linear-scan problems that were fixed |
| 12:33 - 12:48 | 15 | First drafts of this document and the README; consistency review against the code; run from a clean copy |
| 12:48 - 13:04 | 16 | REST adapter and Postman collection; search pressure and recommendation shelf life; LLM placement and prompts; the follow-up question on non-refundable tickets (sent 13:03) |
| 13:04 - 13:16 | 12 | Repository and commits; the plan and the architecture page moved to `docs` |
| 13:16 - 13:41 | 25 | Final pass: run instructions, one Postman request per README row, `GET /recommendations/{pnr}`, an independent review of the whole submission against the assignment text by a separate agent with no other context |
| 13:41 - 13:56 | 15 | Fixes from that review, last check, buffer |

About 1 h 11 min went on understanding, scope and questions, 26 min on building the core and the scale
fixes, 31 min on documents, the REST demo and the LLM design, and the last 52 min on the repository,
the final pass and the review. The same log is in `docs/PLAN.md`.

## 11. AI usage

I used Claude Code (Claude Sonnet) as a pair: I set the scope, constraints and every business
decision; the assistant read the assignment, produced the requirement and question lists, drafted
the plan and the code, and ran the tests. We worked as a discussion first, then a plan split into
tickets, then the code, and the assistant's calculations were checked against the five fixture bookings by hand.

**Something I rejected or corrected.** The assistant proposed a hybrid for the minimum saving: hard
limits, penalties per inconvenience, and then a fixed threshold of 50 units on what is left. I
rejected the fixed number: it treats a harmless same-flight change and a large shift of the trip
alike, and a fixed amount means different things on a 260 USD and a 2,200 EUR ticket. I asked for
the threshold to follow from the inconveniences themselves, with weights I could later calibrate
from human decisions. The assistant kept a small base (it argued that with none, a 1 EUR saving on an
unchanged flight would pass), and we settled on 5% of the fare paid plus a percentage penalty per
inconvenience. On my question whether a penalty should be a percentage of the fare or of the saving,
the assistant showed with a worked example why it must be the fare: a 7% penalty on a 60 EUR saving is
4.20 EUR and lets a 3.5 h later flight through, while on a 500 EUR fare it is 35 EUR and stops it.
Separately, a draft of the currency converter was written against an application-layer port, which
would have broken the dependency rule; it was changed so the domain owns its own exchange-rate
interface and the application port extends it.
