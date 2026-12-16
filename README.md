# Rebooking Copilot (prototype)

For each existing booking, review the currently available fares and produce one structured
recommendation: **rebook or not, to which fare, why, how confident, and the estimated net saving.**

The design, the reasoning behind every rule, and what was left out are in [DESIGN.md](DESIGN.md).
This README is only about running it.

## What it is

A deterministic, offline program with **two ways in that share the same core**:

- **REST** (best for a demo, see "Try it in Postman" below): `./gradlew serve`, then
  `GET /recommendations` for all bookings or `GET /recommendations/{pnr}` for one, as JSON. `POST /recommendations`
  accepts bookings of your own.
- **CLI**: `./gradlew run` reads `fixtures/pnrs.json` and `fixtures/fares_feed.json`.

Both return the same thing. The result is a compact JSON array with the full detail for every booking we
*recommend something for* (`REBOOK`, and `NEEDS_REVIEW` where a human must look). Bookings we leave alone
are explained in the application log instead (CLI: stderr; REST: the server log): one `KEEP` line each,
with the reason every offer was dropped. `--all` (CLI) or `?all=true` (REST) puts every booking in the JSON;
`--pretty` (CLI) indents it.

- **No language model is used** (and none is needed to run it). DESIGN.md explains where a model
  would sit, what it would receive, and why it never touches money.
- **No network, no API keys.** The only exchange rate is a static stub, labelled `STUB` in every
  result that uses it.
- Java 21, hexagonal architecture, Spock tests (130 tests).

## Run it

Requires a JDK 21 or newer on the path (built and tested with JDK 25 compiling to Java 21 bytecode).
The Gradle wrapper downloads Gradle itself.

```powershell
./gradlew build          # compile and run all tests
./gradlew run            # CLI: review the fixtures (JSON on stdout, log and summary on stderr)
./gradlew serve          # REST: start the server on http://localhost:8080 (see below)
```

Or build a launcher once and run it on any files:

```powershell
./gradlew installDist
build/install/rebooking-copilot/bin/rebooking-copilot fixtures/pnrs.json fixtures/fares_feed.json > out.json
```

Exit codes: `0` success, `1` unreadable or invalid input file, `2` wrong usage.

## Try it in Postman (REST)

```powershell
./gradlew serve                 # http://localhost:8080 ; add -Pport=9000 to change the port
```

Import `postman/rebooking-copilot.postman_collection.json` (variable `baseUrl`, default
`http://localhost:8080`) and send the eleven requests in order, or use "Run collection": the ones that
matter carry assertions.

The endpoints:

- `GET /recommendations`: reviews every booking in the server's `fixtures/pnrs.json` and returns the
  recommendations (`REBOOK`, `NEEDS_REVIEW`); the bookings we keep are only in the server log.
- `GET /recommendations/{pnr}`: the recommendation for one reservation code, as just that object. A booking we
  would leave alone is answered too, with the reason each offer was dropped. Unknown code: `404`.
- `POST /recommendations`: for data of your own. The body is one booking, an array, or `{"pnrs": [...]}`.
  `?all=true` also returns the bookings we keep (the same flag works on the `GET` of all bookings).

| # | Request | What it does | Expected |
|---|---|---|---|
| 1 | `GET /health` | liveness check and the fare snapshot in use | `200`, snapshot time, 6 offers |
| 2 | `GET /recommendations` | the server reviews all five bookings from its own file; nothing is sent | `reviewed: 5`, `returned: 3` (QX7T2A, RT5K8B, ZC3N1D) |
| 3 | `GET /recommendations/QX7T2A` | simplest case: same flight, cheaper fare | `REBOOK` OF-1001, net saving 80.00 USD (180 price drop - 100 fee), automatic-eligible |
| 4 | `GET /recommendations/RT5K8B` | EUR ticket, USD offer: currency conversion | `REBOOK`, about 255.56 EUR at the stub rate (1 EUR = 1.08 USD), labelled an estimate, never automatic |
| 5 | `GET /recommendations/ZC3N1D` | profitable (net 140 USD) but the new fare loses refundability | `NEEDS_REVIEW` with `REFUNDABILITY_LOSS` |
| 6 | `GET /recommendations/HB6W9E` | nothing is worth it, still answered because it was asked for | `DO_NOT_REBOOK`: OF-5001 net -90 (60 USD saving, 150 USD fee); OF-5002 departs 14 h 35 min later (hard limit) |
| 7 | `GET /recommendations/NOPE00` | unknown reservation code | `404` and `{"error": "No booking with reservation code NOPE00"}` |
| 8 | `POST /recommendations` (all five) | same data as 2, but sent in the body | QX7T2A, RT5K8B, ZC3N1D |
| 9 | `POST /recommendations?all=true` (all five) | also returns the bookings we keep | 5 results; HB6W9E lists why each of its 2 offers was dropped |
| 10 | `POST /recommendations` one booking | a single object in the body is accepted | `REBOOK` OF-1001 for QX7T2A |
| 11 | `POST /recommendations` invalid body | `{"pnrs":[{"pnr":"BAD"}]}`, a booking with no fields | `400` and `{"error": "Booking #0 is invalid: ..."}`, never a stack trace |

Requests 3 to 6 are one booking from each kind of outcome, so they work well as a short demo.

Response of the list endpoints: `{"fareFeedCapturedAt", "reviewed", "returned", "recommendations": [...]}`, each
recommendation exactly as in the CLI output; `GET /recommendations/{pnr}` returns one recommendation object. Bad input gets a `400` with `{"error": "..."}`. Bookings
we leave alone are written to the server log (`KEEP ...`). The adapter is stateless and reads the
fare snapshot once at start-up (a real deployment would refresh it).

## Example output

Log (stderr) for the five fixture bookings. The two kept bookings are explained here and are not in the JSON:

```
KEEP LM9P4C: No offer reaches its required saving; keep the current booking. | OF-2001: Net saving -90.00 USD is below the required 42.00 USD (base 35.00 USD + inconveniences 7.00 USD)
KEEP HB6W9E: No offer reaches its required saving; keep the current booking. | OF-5001: Net saving -90.00 USD is below the required 13.00 USD (base 13.00 USD + inconveniences 0.00 USD) | OF-5002: Hard limit: Departs 14 h 35 min later than booked (limit 4 h)

QX7T2A   REBOOK         OF-1001   net 80.00 USD      confidence HIGH   auto yes
LM9P4C   DO_NOT_REBOOK  -         net -              confidence HIGH   auto no
RT5K8B   REBOOK         OF-3001   net 255.56 EUR     confidence MEDIUM auto no
ZC3N1D   NEEDS_REVIEW   OF-4001   net 140.00 USD     confidence MEDIUM auto no
HB6W9E   DO_NOT_REBOOK  -         net -              confidence HIGH   auto no
Bookings reviewed: 5 {REBOOK=2, DO_NOT_REBOOK=2, NEEDS_REVIEW=1}, automatic-eligible: 1
Estimated net saving from REBOOK recommendations: {EUR=255.56, USD=80.00}
```

`auto yes` is a flag only: it means the booking would belong to the narrow automatic class, and the prototype never acts. For
QX7T2A it rests on an unconfirmed assumption (the airline credits the whole non-refundable fare, see DESIGN.md section 5).

Why each one comes out this way:

| Booking | Result | Reason |
|---|---|---|
| QX7T2A | `REBOOK` OF-1001 | same flight and fare for 180 USD less; after the 100 USD change fee the net is +80 against a required 24 |
| LM9P4C | `DO_NOT_REBOOK` | two passengers pay a 150 USD change fee to save 60 USD, on a worse basic-economy fare |
| RT5K8B | `REBOOK` OF-3001 | USD offer converted to EUR at a stub rate (1 EUR = 1.08 USD); net 255.56 EUR, flagged as an estimate and not automatic |
| ZC3N1D | `NEEDS_REVIEW` OF-4001 | profitable (+140), but the new fare is not refundable; a human decides |
| HB6W9E | `DO_NOT_REBOOK` | a 60 USD saving does not cover the 150 USD change fee (net -90); the cheaper F9 flight departs 14 h 35 min later (hard limit) |

The JSON (stdout) holds QX7T2A, RT5K8B and ZC3N1D. One recommendation in full (shown indented; the default output is compact):

```json
{
  "pnr" : "QX7T2A",
  "decision" : "REBOOK",
  "chosenOfferId" : "OF-1001",
  "confidence" : "HIGH",
  "autoEligible" : true,
  "autoIneligibleReasons" : [ ],
  "savings" : {
    "currency" : "USD",
    "grossSaving" : "180.00",
    "changeFeeTotal" : "100.00",
    "netSaving" : "80.00",
    "baseThreshold" : "24.00",
    "inconveniences" : [ ],
    "requiredSaving" : "24.00",
    "margin" : "56.00"
  },
  "riskFlags" : [ ],
  "reasons" : [
    "Offer OF-1001 (AA118) costs 300.00 USD per passenger against 480.00 USD booked; gross saving 180.00 USD, change fee 100.00 USD (existing ticket), net saving 80.00 USD.",
    "Required saving 24.00 USD = base threshold 24.00 USD (5% of the fare paid) + inconveniences 0.00 USD; margin 56.00 USD."
  ],
  "rejectedOffers" : [ ],
  "fxUsed" : null,
  "feeUsed" : { "source" : "EXISTING_TICKET", "currency" : "USD", "perPassenger" : "100.00", "total" : "100.00" },
  "fareFeedCapturedAt" : "2026-07-08T09:00:00Z"
}
```

Amounts are exact decimal strings. Every number in `reasons` comes from `savings`, which is
computed by code from the input files.

## Try it on a larger data set

```powershell
./gradlew generateData -Pbookings=10000 -Pseed=42 -PoutDir=data
build/install/rebooking-copilot/bin/rebooking-copilot data/pnrs.json data/fares_feed.json > data/out.json
```

The generator writes synthetic bookings and offers in the fixture format (seeded, so repeatable):
several currencies including one with no configured rate, groups of passengers, round trips,
bookings with no offers, and cheaper-but-worse offers. Measured on a laptop: 10,000 bookings in
about 2 s, 100,000 bookings in about 22 s. The size of the JSON follows the number of
recommendations, not the number of bookings: a pretty-printed dump of all 100,000 was 1.4 GB, and
the compact, recommendations-only output of the same run is about 0.7 GB because this synthetic mix
yields far more recommendations (about 60%) than a real book would. The synthetic mix says nothing
about real-world rebooking rates.

## Layout

```
src/main/java/com/rebooking/
  domain/model/      Money, Booking, FareOffer, Recommendation, PolicyConfig, ...
  domain/service/    OfferMatcher, InconvenienceModel, EquivalenceEvaluator, SavingsCalculator,
                     CurrencyConverter, RecommendationEngine (the deterministic core)
  application/       ReviewBookingsService, ports (inbound use case, outbound sources and sink)
  adapter/           inbound: CLI, REST.  outbound: JSON file sources, JSON sink, stub FX rates
  tools/             DatasetGenerator
src/test/groovy/     Spock specs; the five fixture bookings are the golden cases
fixtures/            the supplied input
docs/                PLAN.md (scope, decisions, order of work), architecture.html (interactive view
                     of the architecture and a decision simulator; open it in a browser)
postman/             a Postman collection for the REST adapter
```

`domain` depends on nothing; `application` depends on `domain`; adapters depend on both. An
ArchUnit test fails the build if that is broken.

## Stubbed or not built

- Exchange rates: one static stub rate (EUR/USD 1.08).
- The decision policy is fixed defaults in code (`PolicyConfig.defaults()`); in production it would
  be per client.
- Not built, described in DESIGN.md: the LLM advisory step, monitoring of
  registered bookings, scheduling, e-mail digests, and anything that acts on a recommendation.
