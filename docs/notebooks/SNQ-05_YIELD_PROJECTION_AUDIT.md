# SNQ-05 yield projection audit

**Disposition:** Y04 fails retained expectations; Y05 fails retained expectations. The affected yield claim remains unqualified. These failures are preserved; no fixture expectation was changed.

## Pinned reproduction

The original reproduction used PRF host revision `0c0134c4b34f121c8b2201657270198425f89f28`. The retained shortfall fixtures were rerun against the updated pinned integration revision `12239ad7198dbcb9bcada8e31a0abf29f03f296a` from its managed checkout. Neither checkout was modified.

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

Both retained reports say `:invariant-violations 0`. That does not satisfy their independent expectations and is not a pass. The same mismatches reproduce at integration `12239ad7`; the observed values indicate the model did not execute the expected recovery/withdrawal progression for these fixtures. Resolving that behavior belongs with the PRF host owner. The notebook presentation cannot establish whether these are intended model semantics or an implementation defect.

## Scope and claim limits

The `yield-provider-scenarios` suite on integration `12239ad7` reported 14/14 scenario entries passing. It uses different Y04/Y05 inputs (`Y04_vault-recovery-claim-deferred` and `Y05_auto-generated-shortfall`) and therefore does not close the retained-fixture failures above.

The hosted `yield-scenarios-workbench` notebook rendered against `prf-host/12239ad7…`; its embedded provider collection displays Y01–Y14 as passing. Those cards use different fixtures from the failing shortfall pair above. The earlier `0c0134c4…` render reported 2/14 passed and 12 failed or errored, while the separate provider suite reported 14/14 passed. The current render does not establish those retained shortfall expectations.

The `yield-demo` Clerk page renders on integration `12239ad7`, but its embedded `scenario-b-shortfall` replay reports `:fail`; page-build success is not a passing replay. The existing `workbench-v2` page cannot be evaluated by the notebook runner because `resolver-sim.protocols.sew` is supplied through the host's `:run` alias rather than its base paths. Adding that alias also exposes divergent `prf-core` namespace copies on the classpath, which the runner correctly rejects. The page remains unqualified pending a compatible pinned dependency projection.

`yield_demo` now leaves absent measurements unknown, displays model fulfillment separately from transfer-paid (unknown because this replay exposes no transfer receipt), and does not infer recoverability from a positive deferred amount. The workbench keeps missing metrics unknown and retains explicit zero values. No actual transfer, external recovery, or Y04/Y05 qualification is claimed.
