# Qualification projection and export gate

`bin/prf-notebooks export` creates a candidate manifest from a retained notebook
evaluation record. It does not publish a site or change `RELEASE.edn`.

The gate ignores status labels stored in the evaluation artifact. It recomputes
the current notebook source hash, rendered output hashes, configured semantic
markers, dependency pins, and (for PRF-hosted notebooks) fixture blob identities.
For Clerk `index.edn`, the recorded SHA-256 is computed after replacing only
process-local JVM object identity hashes inside serialized `#object[...]`
records. Clerk emits those identities for function values, and they vary across
identical renders; all other EDN content and all HTML output bytes remain
hash-bound. Older evaluation records with raw EDN hashes must be rerun to use
this policy.
Fixture identities are checked against `data/notebook-runtime.edn`, the managed
host's pinned Git revision, its `HEAD:<path>` blob or tree IDs, and a clean
working-tree status for the entire managed host checkout. It also checks status
scoped to each fixture file or directory so directory tree pins are verified
and dirty, untracked, or ignored fixture content is detected. Missing fixture
records, changed host revisions, or any tracked/untracked nonignored host
change deny even illustrative export. It separately checks all source projection
roots derived from the pinned host's `deps.edn` (`:paths`, `protocols_src`, and
local dependency roots) with ignored-file reporting enabled, so an ignored `.clj`
source file also blocks export. The render directory must be supplied explicitly
so the hashes are checked against the exact rendered files:

```sh
bin/prf-notebooks export yield-shortfall-partial-withdrawal-fills \
  --scope illustrative \
  --output-root .cache/notebooks/yield-shortfall-partial-withdrawal-fills \
  --classification "synthetic sequential teaching model" \
  --claim-bound "No canonical allocation comparison or observed transfer."
```

For `--scope qualified`, export is denied unless every required dimension is
`pass`, or is `not-applicable` with a reason and bound. Missing evidence,
unknown states, stale source bytes, missing outputs, mismatched hashes, absent
semantic markers, and dependency-pin mismatches cannot produce a qualified
manifest. An illustrative manifest always carries the full multidimensional
projection and the caller's explicit classification and claim bound. Integrity
mismatches deny even illustrative export. Output paths must stay inside the
repository and cannot traverse symlinks; artifact output filenames cannot be
absolute, traverse parent directories, or pass through symlinks.

The ten dimensions are model classification, economic reconciliation,
deterministic replay, independent comparison, structural/integrity/binding/
semantic verification, source authentication, contract execution, researcher
ratification, operational qualification, and publication. Source and rendered
hashes establish identity under their assumptions; they do not establish
economic truth, source authority, researcher acceptance, or publication.

The current projection can independently recompute local source/output and
configured identity checks. It does not have trusted evidence adapters for the
other nine dimensions; those remain `not-run`. Therefore qualified export is
currently impossible with the available evidence. A scoped illustrative
manifest may be emitted only when required identity checks do not fail and, for
hosted notebooks, fixture identities are verified. This is an intentionally
unqualified candidate record, not qualification evidence. Dependency pins and
the pinned PRF-host revision must also be verified before either export scope.

The runner now records the notebook source file SHA-256. Older evaluation
records without that binding remain blocked until rerun. The current repository
does not provide all evidence needed to pass the selected shortfall scope, so a
qualified export remains unavailable. This gate is a candidate manifest check,
not an independent review or release approval.
