# SNQ-05 yield projection audit

**Disposition:** Retained Y04 and Y05 pass against the yield implementation [framework candidate PR #32](https://github.com/protocol-robustness/protocol-robustness-framework/pull/32) at `2cf9c9f7a806827a2b34bee7c9d6473aea74e8f5` (on integration `12239ad7`). The affected notebook claim remains unqualified because the broader evidence and publication gates are incomplete. No fixture expectation was changed.

## Pinned reproduction

The original reproduction used PRF host revision `0c0134c4b34f121c8b2201657270198425f89f28` and integration revision `12239ad7198dbcb9bcada8e31a0abf29f03f296a`. After the yield fixes were committed as `f881c1b2` and `f6077388`, the same retained fixtures were replayed from the unchanged integration checkout with the candidate implementation on the classpath. Both reported `1/1 passed`. They were replayed again against current framework candidate `2cf9c9f7`; both still report `1/1 passed`. Neither fixture nor its expectations were modified.

Commands, run separately from the archive root:

```sh
CLJ_CONFIG=/tmp/pro216-clj-config clojure -M:with-sew -m resolver-sim.core --invariants --protocol yield-v1 --scenario data/fixtures/scenarios/yield/Y04_liquidity-shortfall-withdraw.json
CLJ_CONFIG=/tmp/pro216-clj-config clojure -M:with-sew -m resolver-sim.core --invariants --protocol yield-v1 --scenario data/fixtures/scenarios/yield/Y05_shortfall-affected-recovery.json
```

The original integration-only runs reported `0/1 passed` for each. The fixed-candidate replays reported `1/1 passed`:

| Fixture | Observed failure | Disposition |
| --- | --- | --- |
| `y04-liquidity-shortfall-withdraw` | Original integration-only run: `:expectation-mismatch`; expected deferred `5400`, observed `5500`; expected loss reason `liquidity-shortfall`, observed `liquidity-only`. The candidate replay passes the retained expectations. | Fixed candidate passes. Original failure remains historical evidence; no expectation was edited. |
| `y05-shortfall-affected-recovery` | Original integration-only run: expected status `withdrawn`, observed `unwinding`; expected realized `800`, observed `0`; expected deferred `0`, observed `5500`; expected reclaimed `400`, observed `0`. The candidate replay passes the retained expectations. | Fixed candidate passes. Original failure remains historical evidence; no expectation was edited. |

The original retained reports say `:invariant-violations 0`, which did not satisfy their independent expectations. The candidate implementation addresses the shortfall reason, APY accrual cap, partial-liquidity settlement/custody accounting, recovery ledger reconciliation, and conservation against the recorded pre-settlement value after unrealized yield is cleared. The candidate replay confirms the retained metrics now pass; it does not by itself establish a transfer receipt or independent qualification.

## Scope and claim limits

The `yield-provider-scenarios` suite on integration `12239ad7` reported 14/14 scenario entries passing. It uses different Y04/Y05 inputs (`Y04_vault-recovery-claim-deferred` and `Y05_auto-generated-shortfall`); the retained fixtures were separately replayed against current candidate `2cf9c9f7` and passed.

The hosted `yield-scenarios-workbench` notebook rendered against `prf-host/12239ad7…`; its embedded provider collection displays Y01–Y14 as passing. Those cards use different fixtures from the failing shortfall pair above. The earlier `0c0134c4…` render reported 2/14 passed and 12 failed or errored, while the separate provider suite reported 14/14 passed. The current render does not establish those retained shortfall expectations.

The current candidate's full host validation loads all 56/56 notebooks, including `yield-demo` and `workbench-v2`; the earlier `workbench-v2` namespace-loading failure is no longer reproduced with the pinned runtime. Direct replay now reports `scenario-b-shortfall` as `:pass`, with position status `:unwinding`, deferred value 10,500, and zero haircut. This replay has no transfer receipt and is not qualified evidence. The full host validation report is recorded in framework PR #32.

`yield_demo` leaves absent measurements unknown, displays model fulfillment separately from transfer-paid (unknown because this replay exposes no transfer receipt), and does not infer recoverability from a positive deferred amount. The workbench keeps missing metrics unknown and retains explicit zero values. No actual transfer or external recovery is claimed. Y04/Y05 fixture success and notebook load/replay success do not satisfy independent comparison, source authentication, contract execution, researcher ratification, operational qualification, or publication dimensions; those claims remain unqualified.
