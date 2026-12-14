# PRF notebook visual components

The V1 viewers live in `src/prf/notebooks/visual/` and render within Clerk.
They adapt existing model outputs and evidence; none of the viewers computes
an allocation, verification result, or researcher independence decision.

## Runtime pins

| Library | Pin | Use |
| --- | --- | --- |
| Clerk | `0.18.1158` | Existing executable notebook host and custom Reagent viewers |
| daisyUI theme tokens | `4.12.24` | Scoped light/dark theme variables in `resources/visual/notebook-theme.css` |
| Apache ECharts | `5.5.1` | Economic flows, outcome comparison, bounded-experiment heatmaps |
| Cytoscape.js | `3.30.4` | Relationship and evidence exploration |

The daisyUI reset stylesheet is not loaded. Only its pinned theme tokens are
scoped to `.prf-visual`, so the styles do not reset or replace Clerk's host
styles. ECharts and Cytoscape are loaded by Clerk's existing `d3-require`
viewer support; no separate frontend application or build system is required.

## Viewers

`prf.notebooks.visual.components` provides the shared header, metric cards,
tabs, scenario selector, exact-value table, policy panel, status indicators,
evidence drawer, and provenance footer.

`prf.notebooks.visual.echarts/economic-flow` expects single-asset movement
records with exact amount strings and policy, operation, classification, and
evidence metadata. Different assets cannot be combined without a qualified
conversion basis. `comparison/outcome-comparison` consumes existing baseline,
candidate, difference, invariant, and evidence results. Missing measures are
shown as unavailable. `comparison/strategy-heatmap` displays only retained
bounded experiment cases and labels the declared search scope.

`prf.notebooks.visual.progression/progression` navigates retained steps,
including rejected and failed transitions, before/after snapshots and recorded
invariant checks. Unavailable intermediate states remain unavailable.
`cytoscape/relationship-graph` retains directed edge meaning and
declared/observed/verified status, and selected evidence references can link to
their source notebook. `evidence/coverage-matrix` accepts observed coverage
records; a declared concept cannot be shown as a passing evaluation unless it
was exercised.

## Showcase and publication

The first showcase is `notebooks/withdrawal_observatory.clj`. Run it with the
pinned PRF host using `bin/prf-notebooks run withdrawal-observatory
--with-prf-host`. Its comparison and heatmap use the deterministic synthetic
withdrawal research model. The separate reservation progression is explicitly
identified as a candidate local-EVM reference; it is not presented as the
participant allocation run. The showcase renders a graph derived from retained
manifest fixture relationships and a graph of observed model input/output
relationships. Its restricted 10-unit position is not labelled a refund, and
model allocations are not labelled settled payments. SIM-R06 coverage is
currently marked not run because no applicable coverage artifact is attached.

Static Clerk publication keeps client-side selection, charting, and graph
exploration when the browser can load the pinned libraries. Static output does
not run JVM simulation or verification. It contains only the results and
evidence included when the notebook is built.
