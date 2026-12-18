# Glossary

Plain-language definitions of the terms used across the PRF notebooks. Each
entry states what the term means here; the notebooks state their own scope.

## The framework and this repository

**PRF (Protocol Robustness Framework)**
The framework the notebooks explore. It defines financial mechanisms, runs them
in a simulator, challenges them with adversarial scenarios, and records evidence
about the results. PRF's implementation lives in a pinned dependency, not in this
repository.

**Notebook**
A `.clj` file under `notebooks/`. It combines prose, code, and rendered results
in one page. The file is the source of truth; the rendered page is a view of it.

**Clerk**
The [Clerk](https://clerk.vision) library that turns a notebook file into a
browsable page. This repository runs a local Clerk server on port 7777 by
default.

**Registry (`data/notebooks.edn`)**
The list of notebooks with their titles, summaries, audiences, and maturity
labels. The hub page and navigation are generated from it.

**Hub (`notebooks/index.clj`)**
The landing page. It lists the featured paths first, then the full catalogue.

**Pin, revision, SHA**
A fixed commit of a dependency. Pins make a notebook's result reproducible,
because the same code and inputs are always used. A pin does not make the code
correct.

## Notebook kinds

Each registry entry needs one of these kinds. `bin/prf-notebooks list` shows
the kind for every notebook.

**standalone**
Needs only this repository's dependencies. Prepared with `setup --standalone`.

**package-dependent**
Also needs a pinned PRF package, such as `prf-canonical`. Opt in with
`--with-packages`.

**prf-hosted**
Runs on the pinned PRF host checkout. Opt in with `--with-prf-host`.

**external-application**
Runs against a separately pinned application (currently Sew) with its own
dependency pins. Opt in with `--with-external-application`. Running these
locally does not qualify loading that application in the shared server or on a
public site.

## Maturity labels

The registry gives each notebook a status. Statuses in use are `verified`,
`partial`, `experimental`, `draft`, and `requires-review`. A status describes
the notebook's maturity. It is not a protocol qualification or a deployment
approval.

## Evidence

**Evidence tiers**
Claims in a notebook are labelled by how they were backed:

- `simulator-backed`: replayed against the live state machine, with invariants
  checked at every transition.
- `scenario-backed`: covered by a deterministic or adversarial scenario, over a
  limited parameter range.
- `derivation-backed`: derived analytically or by manual review, without a replay run.
- `not-covered`: no meaningful evidence. The notebook marks these on purpose.

A high-tier claim means a specific scenario passed with the current code and
parameters. It does not show general correctness.

**Evidence graph (DAG)**
A set of artifacts (nodes) connected by declared relationships (edges) with no
cycles. The arrows only record that a relationship was declared. They do not
say the nodes are trusted.

**Reachability**
Whether a path exists between two nodes in a declared graph. A path can be
queried without deciding whether any node or edge is trusted. See
`notebooks/read_only_reachability.clj`.

**Ratification**
An authenticated acceptance of a piece of evidence by a distinct reviewer or
ratifier. Reachability and ratification answer different questions, which is
why the
[research-network learning path](research-network-dag-learning-path.md)
treats them separately.

**Replay**
Running a recorded sequence of actions again against the state machine, to check
that it gives the same result.

**Invariant**
A property that must hold after every step of a simulated run. A violation is
recorded with the step that caused it.

**Golden file**
A saved expected output that a test compares a new run against. A change in the
output shows up as a test failure.

## Mechanisms

**Pro-rata**
Dividing a limited amount in proportion to each claimant's entitlement. When
there isn't enough money to pay every claim in full, each claimant receives the
same fraction of what they are owed.

**Shortfall**
A situation where the money available is less than what is owed or claimed.
Shortfall notebooks show how the mechanism responds.

**Partial fill / partial withdrawal**
Paying only part of a request when the funds available cannot cover all of it.

**Concept**
A named definition in PRF's concept registry, such as a term or mechanism an
application can refer to.

**Manifest**
An index of exact commitments. It names an application or research scope and
points to the exact concepts, artifacts, policies, and evidence rules that
describe it. Validating a manifest checks its declared contract. It does not
show that the design it describes is sound. See
`notebooks/prf_manifest_v1.clj`.

**Canonical package (`prf-canonical`)**
The pinned library that defines PRF's canonical identities. The
`portable-canonical-package` notebook imports it directly.

## Other applications

**Sew**
A separate application built on PRF, with its own pinned protocol model and
economics packages. The notebooks that use Sew APIs run in the external-application
kind and are kept separate from the ordinary PRF host.
