# SNQ-05 yield projection audit

**Disposition:** Y04 fails retained expectations; Y05 fails retained expectations. The affected yield claim remains unqualified. These failures are preserved; no fixture expectation was changed.

## Pinned reproduction

The reproduction used an archive of PRF host revision `0c0134c4b34f121c8b2201657270198425f89f28` at `/tmp/prf-host-0c0134c4`, with the host's checked-in fixture roots. The archive was taken from the local PRF Git object database; the checkout itself was not modified.

Commands, run separately from the archive root:

```sh
CLJ_CONFIG=/tmp/pro216-clj-config clojure -M:with-sew -m resolver-sim.core --invariants --protocol yield-v1 --scenario data/fixtures/scenarios/yield/Y04_liquidity-shortfall-withdraw.json
CLJ_CONFIG=/tmp/pro216-clj-config clojure -M:with-sew -m resolver-sim.core --invariants --protocol yield-v1 --scenario data/fixtures/scenarios/yield/Y05_shortfall-affected-recovery.json
```

The single-scenario runner labels these non-canonical runs and reports `0/1 passed` for each:

| Fixture | Observed failure | Disposition |
| --- | --- | --- |
| `y04-liquidity-shortfall-withdraw` | `:expectation-mismatch`; expected deferred `5400`, observed `5500`; expected loss reason `liquidity-shortfall`, observed `liquidity-only`. The retained report also records status and metric readings as nil for the terminal/status and principal/deferred/loss-reason checks, despite its metrics map containing principal `10000`, deferred `0`, and realized `800`. | Preserve failing expectation and report. No status/metric promotion. |
| `y05-shortfall-affected-recovery` | `:expectation-mismatch`; expected status `withdrawn`, observed `unwinding`; expected realized `800`, observed `0`; expected deferred `0`, observed `5500`; expected reclaimed `400`, observed `0`. | Preserve failing expectation and report. Recovery was requested by the scenario, but no reclaimed amount was observed. |

Both retained reports say `:invariant-violations 0`. That does not satisfy their independent expectations and is not a pass. The observed values indicate the model did not execute the expected recovery/withdrawal progression for these fixtures; resolving that behavior belongs with the PRF host owner. The notebook presentation cannot establish whether these are intended model semantics or an implementation defect.

## Scope and claim limits

The `yield-provider-scenarios` suite was also run on the same pinned host and reported 14/14 scenario entries passing. It uses different Y04/Y05 inputs (`Y04_vault-recovery-claim-deferred` and `Y05_auto-generated-shortfall`) and therefore does not close the retained-fixture failures above.

The hosted `yield-scenarios-workbench` notebook was also rendered against `prf-host/0c0134c4…`. Its embedded JSON replay collection reports 2/14 passed and 12 failed or errored, while the separate pinned EDN suite command above reports 14/14 passed. The page now exposes requested versus returned result counts and per-scenario outcome/halt/error dispositions. This execution-path discrepancy remains unresolved. The notebook CLI returns success for a rendered page even when its embedded scenario collection contains failures, so CLI render success is not a scenario-suite pass.

The `yield-demo` Clerk page rendered successfully after the projection changes. The existing `workbench-v2` page could not be evaluated: Clerk analysis fails while parsing the pinned host file `resolver_sim/protocols/sew/dispute_resolution_closure.clj` with `Invalid keyword: sew/adjudication-instance/root` (line 74, column 63). This is outside the notebook change and prevents a fresh render check of its metric-table changes.

`yield_demo` now leaves absent measurements unknown, displays model fulfillment separately from transfer-paid (unknown because this replay exposes no transfer receipt), and does not infer recoverability from a positive deferred amount. The workbench keeps missing metrics unknown and retains explicit zero values. No actual transfer, external recovery, or Y04/Y05 qualification is claimed.
