# Qualification projection and export gate

`bin/prf-notebooks export` creates a candidate manifest from a retained notebook
evaluation record. It does not publish a site or change `RELEASE.edn`.

The gate ignores status labels stored in the evaluation artifact. It recomputes
the current notebook source hash, rendered output hashes, configured semantic
markers, and dependency pins. The render directory must be supplied explicitly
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

The runner now records the notebook source file SHA-256. Older evaluation
records without that binding remain blocked until rerun. The current repository
does not provide all evidence needed to pass the selected shortfall scope, so a
qualified export remains unavailable. This gate is a candidate manifest check,
not an independent review or release approval.
