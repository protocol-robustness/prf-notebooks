PRF Notebook Visual Components V1
Economic Flows, Progression, Comparative Outcomes and Evidence Exploration

Status: Proposed minimal implementation contract
Repository: protocol-robustness/prf-notebooks
Related task: SIM-R12 — PRO-279
Reference showcase: Protected Withdrawal Simulation
1. Approach
- Retain Clerk as the executable research environment, introducing daisyUI for consistent styling, ECharts for economic visualisations and Cytoscape.js for relationship exploration.
- Build a small collection of reusable visual components that consume existing PRF artifacts.
- Deliver one compelling withdrawal simulation notebook before extending the components across other applications.
2. Objective
Transform PRF notebooks from primarily technical demonstrations into polished, interactive research experiences that allow unfamiliar users to:
- Understand an application's purpose and economic behaviour.
- Explore execution and accounting progression.
- Compare mechanisms and participant outcomes.
- Examine adversarial strategies and counterexamples.
- Navigate manifests, concepts, relationships and evidence.
- Independently reproduce findings.
The presentation should be accessible to clients, researchers and engineers without compromising technical precision.

V1 is a visual component library within the existing notebook repository, not a new frontend application or presentation platform.
3. Technology selection
Clerk + Reagent
Existing notebook host, computation and interactive state










daisyUI
Presentation and controls











ECharts
Economic visualisation











Cytoscape
Graph exploration


Reusable PRF notebook viewers
Flows · Progression · Comparisons · Coverage · Evidence

Live Clerk
Executable exploration

Static publication
Public research reports



Plain text: Clerk and Reagent → daisyUI, ECharts and Cytoscape → reusable PRF viewers → live notebooks and static publications.
Technology	Responsibility
Clerk	Notebook execution and publication
Reagent	Local viewer state and interaction
daisyUI	Consistent UI styling and components
Apache ECharts	Economic and analytical visualisation
Cytoscape.js	Evidence and relationship graphs
Vega-Lite and Plotly	Retain existing useful visualisations
Perfetto	External detailed trace inspection under existing SIM-R12 scope

V1 SHALL NOT require React Flow, Plasmic, a separate React application or another frontend build system unless a minimal integration test establishes that one is unavoidable.
4. Presentation principles
Principle	Requirement
Accessible first	Explain the economic problem before presenting implementation details
Evidence-backed	Render actual artifacts wherever available
Progressive disclosure	Move from summary to detailed examination
Consistent	Reuse visual conventions across notebooks
Interactive	Allow selection, comparison, progression and inspection
Reproducible	Provide exact source, manifest, policy and execution references
Honest	Distinguish simulated, observed, verified and illustrative results
Portable	Support live Clerk and static HTML where practical
Lightweight	Avoid unnecessary abstractions and dependencies

A visualisation SHALL NOT become a competing implementation of an economic calculation, invariant evaluator or verification mechanism.
5. Shared presentation foundation
5.1 Minimal component structure
The following is a suggested structure within prf-notebooks:
src/prf/notebooks/
  visual/
    theme.clj
    components.clj
    echarts.clj
    cytoscape.clj
    progression.clj
    comparison.clj
    evidence.clj

notebooks/
  withdrawal_observatory.clj

resources/
  visual/
    notebook-theme.css
    vendor/

test/prf/notebooks/
  visual/
    viewers_test.clj


Adapt these locations to existing repository conventions.

Do not create a separately published visual components package in V1.
5.2 Common presentation components
daisyUI and existing Hiccup rendering SHOULD provide:
Component	Purpose
Application header	Explain the use case
Metric cards	Display economic and assurance outcomes
Tabs	Switch between exploration views
Scenario selector	Choose simulation cases
Progression controls	Navigate successive states
Comparison panels	Examine baseline and candidate
Status indicators	Display actual qualification status
Evidence drawer	Inspect selected artifacts
Policy panel	Explain governing assumptions
Data tables	Provide exact, copyable values
Provenance footer	Source revision, run root and reproduction references

A single consistent theme SHALL support light and dark presentation where compatible with the Clerk host.

The daisyUI stylesheet SHALL be pinned and tested for CSS conflicts. Avoid loading global reset styles that break existing Clerk notebooks.
6. ECharts economic flow viewer
Component: economic-flow

Use Sankey visualisation to explain the movement and classification of capital.
Reference demonstration
Where does the capital go?
Illustrative protected withdrawal reference — 80 unitsRequested100

Allocated70

Unmet requests30



Plain-text equivalent: Gross capital 80 → allocatable 70 and restricted reserve 10 → Alice 35, Bob 21, Carol 14. Unmet requests total 30.
Required functionality
The viewer SHALL support multiple capital sources, restricted positions, economic allocations, custody and realised payments, with participant and asset identities preserved.

Selecting a flow SHOULD reveal its amount, classification, policy, originating operation and evidence reference.

Illustrative invocation:
(visual/economic-flow
  {:nodes nodes
   :links capital-movements
   :unit :synthetic-usd
   :evidence-root evidence-root})


Inputs SHALL be derived from existing artifacts. The viewer SHALL NOT calculate an allocation.

Different assets or denominations SHALL NOT be aggregated without a qualified conversion basis.
Reuse
The same component should support pro-rata distribution, protected withdrawals, appeal-bond disposition, researcher rewards, staking and economic recipes.
7. Interactive progression viewer
Component: progression

Allow researchers to examine successive states of an economic or assurance programme.
Explore the withdrawal progression
Illustrative reference statesStarting statement
Step 1 of 6




Uncommitted capital70




Allocated, unpaid0




Cumulative payments0




Restricted capital10




70

10


Establish the initial capital classification.
Capital reconciliation: 70 + 0 + 0 + 10 = 80


Required functionality
Element	Behaviour
Step selector	Navigate retained progression states
Before/after comparison	Identify changed economic positions
Operation details	Show action, actor and applicable policy
Invariant results	Display actual evaluated checks
Evidence reference	Inspect supporting artifacts
Failure and recovery	Show rejected operations, outstanding effects and subsequent recovery

The progression viewer SHALL support rejected and failed transitions, not just successful execution.

Missing intermediate states SHALL be marked unavailable rather than interpolated.

The component SHOULD work with both economic progression and assurance progression.
(visual/progression
  {:steps retained-progression
   :metrics displayed-metrics
   :selected-step 0})


8. Comparative outcome viewer
Component: outcome-comparison

Present differences between mechanisms, strategies, policies and participant outcomes using ECharts or existing Vega-Lite support.
Compare withdrawal mechanisms
Illustrative model: equal-priority claimants and fixed allocatable capital of 70 unitsWithdrawal orderAlice → Bob → Carol

First come, first served

Protected pro-rata

Alice

Request: 50


50



35


Bob

Request: 30


20



21


Carol

Request: 20


0



14



Participant	Baseline	Protected	Difference
Alice	50	35	-15
Bob	20	21	+1
Carol	0	14	+14
Total	70	70	0

Both mechanisms conserve the distributed capital, but their participant outcomes differ materially.
Required comparison dimensions
The component SHALL display baseline and candidate identity, comparable scope, participant outcomes, exact differences, applicable policies, invariant results, first material divergence and evidence references.

It SHALL consume existing SIM-R09–11 comparison results.

Non-comparable measures SHALL be explicitly identified. Missing measures SHALL NOT be rendered as zero.

The same component SHOULD support withdrawal strategies, economic policies, researcher independence policies, incentive mechanisms and implementation comparisons.
9. Adversarial exploration viewer
Component: strategy-heatmap

Use ECharts heatmaps and existing statistical viewers to display the results of bounded adversarial experiments.
Incentive to withdraw first
Illustrative additional recovery compared with ideal proportional allocationThe production viewer will consume retained experiment results and expose their exact search scope.
Supported research dimensions
Dimension	Example
Liquidity	Withdrawal race advantage
Ordering	Participant-level recovery differences
Request splitting	Rounding exploitation
Recovery	Advantage from manipulating later rounds
Bond amount	Incentives to submit invalid challenges
Independence policy	Coalition effectiveness
Reward policy	Researcher strategy outcomes

V1 requires only one actual withdrawal experiment visualisation.

The viewer SHALL expose the declared search scope, observed cases, assumptions, seeds where applicable and references to counterexamples.

Absence of an observed counterexample SHALL NOT be presented as proof of robustness.
10. Cytoscape relationship explorer
Component: relationship-graph

Provide one reusable graph viewer rather than separate implementations for manifests, evidence, concepts and researcher relationships.
Application and evidence explorer
Illustrative graph — select a node to inspect its meaningAllocation
Allocation
Contains the verified allocation result and its inputs.
Connected relationshipsPolicy · Starting statement · Settlement · Accounting


Plain-text equivalent: Manifest references policies, starting statements and concepts. Allocation produces settlement and accounting evidence. Independent examination relates findings, challenges and ratification to that evidence.
Graph requirements
Capability	V1 requirement
Node selection	Inspect definition, identity and evidence
Zoom and pan	Explore larger graphs
Filtering	Select node and relationship types
Neighbourhood exploration	Inspect immediate dependencies
Directed layout	Present causal and dependency relationships
Status presentation	Render actual evidence and verification status
Evidence references	Navigate to canonical artifacts

Every relationship SHALL retain its actual meaning.

For example, a manifest referencing a policy is not equivalent to an operation executing that policy. An evidence relationship does not necessarily establish verification.

The viewer SHALL distinguish declared relationships from observed or independently verified relationships.

Cytoscape is a presentation and exploration tool, not a source of researcher independence determinations or canonical graph authority.
11. Concept and invariant coverage viewer
Component: coverage-matrix

Reuse existing concept definitions and observed coverage artifacts.
Concepts exercised by withdrawal
Illustrative coverage presentation — not a qualification reportConcept	Declared	Exercised	Result
Conservation			Pass
Entitlement			Pass
Partial fill			Pass
Pro-rata fairness			Pass
Recovery			Not run
Split resistance			Counterexample
Ratification			Unknown


The implementation SHALL consume SIM-R06's observed coverage results.

Listing a concept in a manifest SHALL NOT count as successful evaluation of that concept.

A successfully reproduced counterexample SHALL be distinguishable from a failed simulation run.
12. Shared viewer interfaces
Keep the interfaces simple and data-driven.
(visual/economic-flow flow-data)

(visual/progression progression-data)

(visual/outcome-comparison comparison-data)

(visual/strategy-heatmap experiment-data)

(visual/relationship-graph graph-data)

(visual/coverage-matrix coverage-data)

(visual/artifact-inspector artifact)


These are illustrative public functions, not mandatory namespace or schema definitions.

Where necessary, introduce small presentation adapters that transform existing PRF artifacts into the structures required by ECharts and Cytoscape.

Do not introduce a universal presentation schema, declarative UI language, component registry or frontend plugin architecture.
13. Artifact and verification boundaries
Canonical PRF artifacts
Manifests · Statements · Outcomes · Receipts · Evidence

Small read-only adapters
Extract presentation values and references

ECharts options
Economic and comparison data

Cytoscape elements
Nodes and relationships



Interactive Clerk viewers


Plain text: Canonical artifacts → Small read-only adapters → Library-specific presentation data → Clerk viewers.

Every significant displayed outcome SHOULD be traceable to its source artifact.

The adapters MAY organise and format data. They SHALL preserve exact economic amounts, units, identity and verification semantics.

Where JavaScript numeric precision is insufficient, retain exact values as strings or appropriate exact representations. Approximate chart coordinates must not become authoritative accounting values.
14. First showcase — Withdrawal Simulation Observatory
Upgrade the existing notebooks/withdrawal_observatory.clj rather than creating a competing withdrawal notebook.

The intended experience is:
Protected Withdrawal
PRF Research Observatory

OverviewManifestProgressionCompareAdversarialForensics

What happens when everyone wants to withdraw, but there isn't enough capital?

Compare withdrawal mechanisms and examine how economic policies affect each participant.
Requested100

Available70

Restricted10




Requested

Allocated


015304560AliceBobCarol
















Design prototype — illustrative fixture values, not connected to a PRF execution.
Showcase requirements
The notebook SHALL include the economic problem, application manifest, participant roles, policies, capital flow, interactive progression, baseline comparison, adversarial findings and evidence navigation.

The experience SHOULD initially use retained verified fixtures and subsequently consume live simulation results without needing a different visual implementation.
15. Live and static functionality
Capability	Live Clerk	Static publication
Economic flow	Interactive	Interactive
Progression over retained states	Interactive	Interactive where client-side
Graph exploration	Interactive	Interactive
Baseline comparison	Interactive	Interactive over published data
Run a new simulation	Supported through existing execution integration	Not required
Independent verification	Existing executable capabilities	Retained results and reproduction instructions
Evidence inspection	Supported	Supported for included public artifacts

Static publication SHALL NOT imply that JVM-based simulation or verification is occurring in the browser.

Client-side exploration should remain available where supported by the pinned Clerk runtime.
16. Implementation work packages
These are small work packages within the existing notebook modernisation and SIM-R12 work, not a new project.
ID	Work package	Estimate
NVC-01	Library integration and consistent styling	3–5 hours
NVC-02	Economic flow and progression viewers	4–6 hours
NVC-03	Comparative outcomes and heatmaps	3–5 hours
NVC-04	Cytoscape evidence and relationship explorer	3–5 hours
NVC-05	Withdrawal showcase and qualification	4–6 hours

NVC-01 — Visual foundation
Test daisyUI, ECharts and Cytoscape integration against the pinned Clerk runtime. Establish pinned library versions, scoped styling, viewer lifecycle handling and static publication compatibility.

Acceptance: each library renders one functional example without breaking existing notebooks or introducing an unnecessary frontend build process.
NVC-02 — Economic flows and progression
Implement reusable capital flow and progression components against retained withdrawal artifacts.

Acceptance: users can inspect the 80-unit capital classification, 70-unit allocation, individual realised withdrawals and separate 10-unit refund without confusing allocation with settlement.
NVC-03 — Comparative outcomes
Implement reusable participant comparison and one adversarial heatmap using existing comparison or experiment artifacts.

Acceptance: actual baseline and candidate results match canonical reporting; missing and non-comparable values are preserved; counterexamples remain inspectable.
NVC-04 — Relationship exploration
Implement one reusable Cytoscape viewer with selection, inspection, filtering and basic directed layouts.

Acceptance: the same viewer renders a manifest relationship graph and an actual evidence graph without redefining either model.
NVC-05 — First showcase
Integrate the components into the withdrawal observatory. Validate public-facing presentation, artifact references, live interaction and static publishing.

Acceptance: an unfamiliar user can understand the economic problem, compare outcomes, follow execution and inspect supporting evidence.
17. Dependency and implementation order
NVC-01 — Visual foundation


NVC-02
Flows and progression

NVC-03
Comparisons

NVC-04
Evidence graphs



NVC-05 — Withdrawal showcase


Plain text: NVC-01 → NVC-02, NVC-03 and NVC-04 in parallel → NVC-05.

Presentation work MAY begin against retained fixtures independently of full EAS completion.

Final comparison and coverage views depend on the availability of applicable SIM-R11 and SIM-R06 artifacts. Their absence SHALL NOT prevent the initial visual integration work.
18. Acceptance criteria
V1 qualification checklist

0 / 12


[ ] Pinned Clerk runtime compatibility demonstrated
[ ] daisyUI styling does not break existing notebooks
[ ] ECharts economic flow viewer operational
[ ] Interactive progression uses retained states
[ ] Participant comparison matches canonical artifacts
[ ] At least one actual adversarial experiment presented
[ ] Cytoscape renders manifest and evidence relationships
[ ] Missing evidence never displays fabricated success
[ ] Illustrative and executed results clearly distinguished
[ ] Exact economic values available in plain-text tables
[ ] Live and static presentation limitations documented
[ ] Withdrawal showcase reproducible from pinned inputs

19. Explicitly out of scope
V1 excludes a visual application builder, new frontend framework, custom charting engine, generic UI language, separate visualization service, graph database, new simulation engine, comprehensive design system and a full migration of existing notebooks.

Plasmic and React Flow remain potentially valuable for future application-building experiences, but are not prerequisites.
20. Investment and expected value
Engineering investment2–3.5 days
Indicative total
Initial showcase1 use case
Protected withdrawal

The important benefit is subsequent reuse.
Future notebook	Reusable components
Pro-rata programme	Flows, progression, manifest graph
Researcher ratification	Relationships, decisions, evidence
Appeal-bond simulation	Flows, progression, outcomes
Researcher incentives	Comparisons, payoff heatmaps
Accounting and recovery	Progression, reconciliation, forensics
Build-use-case-application	Manifest and concept exploration
Economic recipes	Flows, execution progression
Network execution	Relationships, timelines, evidence

The objective is for subsequent notebook authors to concentrate on the research question, executable model and evidence, rather than repeatedly building visual infrastructure.
