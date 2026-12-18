# PRF Notebooks

Interactive notebooks that explain and check the Protocol Robustness Framework
(PRF). Each notebook runs real PRF code on a recorded input and shows the raw
data, where it came from, and how far its conclusions reach. They are written
in [Clerk](https://clerk.vision), so the code and its results appear together
in a browser page.

> **Evidence, not endorsement.** A notebook that runs successfully shows what
> its pinned workload produces. It does not, on its own, show that PRF or any
> application is complete, production-ready, or independently qualified. Each
> notebook states its own scope; read that before relying on its conclusions.

New to PRF? The [glossary](docs/notebooks/GLOSSARY.md) defines the terms used
across the notebooks.

## Quick start

You need Java 17 or newer and the [Clojure CLI](https://clojure.org/guides/install_clojure).
The first run downloads the pinned PRF dependency and other Maven artifacts, so
it needs network access and can take several minutes.

1. From the repository root, start the local viewer:

       clojure -M:prf-host:serve

2. Open the hub at <http://localhost:7777/notebooks/index.clj>.
3. If you are new, begin with the
   [Read-only Reachability notebook](http://localhost:7777/notebooks/read_only_reachability.clj).
   It needs no prior PRF knowledge and works only on a small in-memory graph.

If port 7777 is already in use, choose another port:

    PRF_NOTEBOOK_PORT=7779 PRF_NOTEBOOK_API_PORT=7780 clojure -M:prf-host:serve

This starts a local process only. It does not publish anything.

## Where to start

New to PRF? Read these four in order (the hub shows the same route):

1. [Read-only Reachability](http://localhost:7777/notebooks/read_only_reachability.clj)
2. `pro-rata-programme-progression`
3. `withdrawal-policy-comparison`
4. `independently-examine-allocation`

Other entry points, by goal:

| If you want to… | Start with |
|-----------------|------------|
| Learn how evidence graphs and paths work | [Read-only Reachability](http://localhost:7777/notebooks/read_only_reachability.clj) |
| See what happens when there isn't enough money to pay everyone | `pro-rata-programme-progression` |
| See how an application's definition becomes an outcome | `manifest-to-outcome` |
| Check whether an allocation claim is supported | `independently-examine-allocation` |
| See what changes when participants act strategically | `withdrawal-policy-comparison` |
| Follow reachability and reviewer ratification step by step | [Reachability and Ratification](http://localhost:7777/notebooks/reachability_and_ratification.clj) |
| Work through a signed checkpoint-head conflict | [Network checkpoint-head observation](http://localhost:7777/notebooks/network_checkpoint_head_observation.clj) |

Researchers can also follow the
[Research Network DAG learning path](docs/notebooks/research-network-dag-learning-path.md),
which separates graph reachability, authenticated ratification, and the extra
pieces needed for network-published evidence.

The hub lists the featured paths first and the full catalogue below them. Each
entry carries a maturity label (for example `verified`, `partial`, or
`experimental`). Labels describe the notebook, not the protocol.

## Repository contents

- `notebooks/`: Clerk notebook sources, one file per notebook.
- `data/notebooks.edn`: the notebook registry. It supplies the titles, summaries,
  and maturity labels shown on the hub.
- `data/notebook-runtime.edn`: how each notebook gets its dependencies (see
  [notebook kinds](#notebook-kinds)).
- `src/notebooks/serve.clj`: the Clerk server entry point.
- `docs/notebooks/`: authoring, style, and export guidance, plus the
  [glossary](docs/notebooks/GLOSSARY.md).

## Notebook kinds

`bin/prf-notebooks list` shows what each notebook needs. Every notebook is one
of four kinds:

- **standalone**: needs only this repository. Prepare it with `setup --standalone`.
- **package-dependent**: also needs a pinned PRF package. Opt in with `--with-packages`.
- **prf-hosted**: runs on the pinned PRF host checkout. Opt in with `--with-prf-host`.
- **external-application**: runs against a separately pinned application (currently
  Sew). Opt in with `--with-external-application`.

The eleven notebooks that directly use Sew APIs run in their own pinned
external-application profile. Their builds are local only and do not qualify
loading Sew into the shared Clerk server or public hosting.

## Running notebooks from the command line

`bin/prf-notebooks` prepares sources and runs notebooks. It needs
[Babashka](https://babashka.org) and the Clojure CLI, and it works from any
working directory.

    bin/prf-notebooks list
    bin/prf-notebooks setup --standalone
    bin/prf-notebooks run hardening-artifact

    bin/prf-notebooks setup --packages
    bin/prf-notebooks run portable-canonical-package --with-packages

    bin/prf-notebooks setup --prf-host
    bin/prf-notebooks run report --with-prf-host

    bin/prf-notebooks setup --external-application
    bin/prf-notebooks run ef-demo-pro-rata-allocation --with-external-application
    bin/prf-notebooks run appeal-analysis --with-external-application

    bin/prf-notebooks build-homepage

`setup --all` prepares every kind. If a managed checkout is missing, the
selected command prepares it at its locked revision before evaluation.
`build-homepage` renders the visitor hub with the pinned PRF host and records
its source digests and dependency revision in
`qualifications/research-lab-homepage.edn`.

## Before proposing changes

Validate the registry and the runner:

    bin/prf-notebooks list
    PRF_NOTEBOOKS_REPO="$PWD" clojure -Srepro -M:test

`bin/prf-notebooks list` checks that every runnable registry entry has a source
file in this repository and a notebook kind. Archived metadata lives under
`:archived-notebooks` and is excluded from navigation and setup.

## For maintainers

### Sources, pins, and caches

- Managed sources are cached under `~/.cache/prf-notebooks`, or under
  `PRF_NOTEBOOKS_CACHE`. The runner creates and checks out directories only
  inside that cache and never changes an existing PRF checkout.
- The framework URL, immutable revision, and runtime classpath aliases are locked
  in `data/notebook-runtime.edn` and checked against `deps.edn` before setup or
  evaluation. The ordinary PRF host is pinned to `1b78c9a`; the Sew external
  profile uses the PRF core revision Sew declares (`4c4b9ac`).
- For PRF-hosted notebooks, the runner builds a restricted classpath from the
  pinned PRF checkout's `src`, protocol, resource, and contract paths. It
  excludes this repository's root so notebook files cannot shadow the host's
  sources. It also omits PRF's older `src/notebooks/serve.clj`, because this
  repository owns the server entry point. Canonical namespaces must never
  appear twice on the classpath.
- The runner passes the managed PRF root as the JVM `user.dir` for hosted
  notebooks, so relative reads of PRF-owned `data/`, `etc/`, `results/`, and
  `scenarios/` resolve against that root.
- `portable-canonical-package` imports the pinned `prf-canonical` package
  directly. Its example uses its own domain tag and does not change any PRF
  canonical identities.
- Qualification records include the source revision, fixture tree identities,
  the normalized resolved classpath, output marker checks, and output hashes.

### Source snapshot, release, and publication

- The source snapshot is recorded in `PROVENANCE.md`.
- Release qualification and publication status are tracked separately in
  `RELEASE.edn`. A passing notebook render is not a release qualification.

### Local server versus public site

`clojure -M:prf-host:serve` starts a local Clerk process. The public PRF website
serves Clerk through infrastructure-managed services. That deployment is
configured in the `infra` repository and must pin this repository's immutable
revision before it can serve these sources.
