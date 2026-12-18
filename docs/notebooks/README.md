# Notebook Guide (Clerk)

This guide covers the notebooks in this repository: what they are, which ones
to read first, how to run them, and how to read the evidence they present. For
setup commands, see the [root README](../../README.md). For term definitions,
see the [glossary](GLOSSARY.md).

> **PRF integration checkout:** Some notebooks, and the `bb` and `make` tasks
> they mention, belong to the `protocol-robustness-framework` checkout. This
> repository does not provide those tasks. Run notebooks here with
> `bin/prf-notebooks` as described in the root README.

Each notebook is a Clerk page built from one `.clj` file. The registry in
[`data/notebooks.edn`](../../data/notebooks.edn) holds its title, summary,
audience, and maturity label. Notebooks are evidence-oriented: each one shows
the raw data, where that data came from, and how confident the evidence makes
it, rather than showing only a status badge.

## Where to start

| File | What it shows | Good for |
|------|---------------|----------|
| `notebooks/read_only_reachability.clj` | An in-memory evidence graph: declared paths, shortest paths, disconnected nodes, dangling edges, and cycles | First visit; anyone new to PRF |
| `notebooks/reachability_and_ratification.clj` | Evidence reachability, plus distinct authenticated reviewer acceptance and ratifier adoption | Researchers, reviewers, auditors |
| `notebooks/prf_manifest_v1.clj` | What a manifest binds, what validation establishes, and how a valid manifest can still describe a defective design | Developers, protocol designers |
| `notebooks/invariant_failures.clj` | Per-scenario invariant violations, trace replay, and failure classification | Engineers debugging invariant regressions |
| `notebooks/game_theory_artifact.clj` | A validation story with equilibrium analysis | Protocol researchers |
| `notebooks/dispute_resolution.clj` | Dispute lifecycle, state machine, adversarial coverage, invariants, escalation, and open gaps (external-application kind) | Protocol reviewers, integrators, security researchers |
| `notebooks/workbench_v2.clj` | Adversarial validation workbench (v2): generalized scenario exploration (external-application kind) | Engineers, security researchers |
| `notebooks/xtdb_temporal_explorer.clj` | Bitemporal "effective then" versus "known then" queries and replay failure archaeology over a seeded XTDB | Engineers, operators |
| `notebooks/pro_rata_programme_progression.clj` | A constructed shortfall case followed through funding, claims, and accounting | Engineers, grant reviewers |
| `notebooks/withdrawal_policy_comparison.clj` | What changes under a shortfall when participants withdraw in different orders | Security researchers |
| `notebooks/independently_examine_allocation.clj` | Checking whether a published allocation claim is supported | Independent researchers |

The Evidence Workbook (`notebooks/blocked/report.clj`) is not listed here: its
registry status is `requires-review`, so it is not a newcomer entry point.

The full catalogue is on the hub page and in the registry.

---

## Running notebooks

Start the viewer from the repository root:

```bash
clojure -M:prf-host:serve
```

Then open <http://localhost:7777/notebooks/index.clj>. Notebooks that need
other setup, such as package, PRF-host, or external-application sources, are
run with `bin/prf-notebooks`. The root README lists each command.

```bash
bin/prf-notebooks list                       # every notebook and its kind
bin/prf-notebooks run read-only-reachability --with-prf-host   # run one notebook by registry ID
```

The XTDB explorer seeds a live XTDB before it runs. Its setup tasks are part of
the PRF integration checkout, not this repository.

---

## Evidence model

### What these notebooks prove and do not prove

Notebooks present **simulator-backed evidence**, not formal proofs. Each claim
is classified by how it was backed:

| Tier | Label | Meaning |
|------|-------|---------|
| **High** | `simulator-backed` | Replayed against the live state machine; invariants checked at every transition |
| **Medium** | `scenario-backed` | Covered by a deterministic or adversarial scenario; limited parameter range |
| **Low** | `derivation-backed` | Derived analytically or by manual review; not yet backed by a replay run |
| **Missing** | `not-covered` | No meaningful evidence; the notebook marks these explicitly |

A **High** rating means this specific scenario passed in the current code at the
current parameter values. It does not guarantee:

- generalization to all parameter ranges,
- the absence of edge cases not yet modeled,
- formal correctness.

A **Missing** rating is intentional. The notebooks are designed to make gaps
visible rather than hide them.

### Confidence tiers in the dispute resolution notebook

`dispute_resolution.clj` uses four confidence levels:

| Level | Criteria |
|-------|---------|
| **High** | Simulator-backed, deterministically replayed, invariant-checked across ≥10 scenarios; golden-file regression test in place |
| **Medium** | Covered by ≥1 scenario; narrow parameter range; no known failures but untested at boundary conditions |
| **Low** | Derivation only, or single happy-path scenario; no adversarial coverage |
| **Missing** | No scenario, no test, no derivation; acknowledged open gap |
