;; # PRF Manifest V1: Exact Definitions, Evidence, and Defects
;;
;; **In plain words:** Explains what a manifest is: an index that commits to
;; exact artifacts and makes their intended relationships visible. It does not
;; make those definitions sound or prove that an operation happened. It also
;; shows defects a valid manifest can still contain.
;;
;;
;; A manifest connects existing PRF definitions. It commits to exact artifacts
;; and makes their intended relationships inspectable; it does not make those
;; definitions sound, authorize an operation, or prove an execution occurred.

^{:nextjournal.clerk/toc true
  :nextjournal.clerk/dark-mode true
  :nextjournal.clerk/visibility {:code :fold}}
(ns notebooks.prf-manifest-v1
  #:nextjournal.clerk{:visibility {:code :fold}}
  (:require [nextjournal.clerk :as clerk]))

;; ## A manifest is an index of exact commitments

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/html
 [:div {:style {:background "#0f172a" :color "#f8fafc" :padding "28px"
                :borderRadius "10px" :marginBottom "24px" :maxWidth "960px"}}
  [:div {:style {:color "#7ADDDC" :fontFamily "monospace" :fontSize "12px"
                 :fontWeight 700 :letterSpacing "0.08em" :marginBottom "10px"}}
   "PRF MANIFEST V1"]
  [:h1 {:style {:fontSize "28px" :margin "0 0 12px" :lineHeight "1.2"}}
   "One definition, bound to its exact dependencies."]
  [:p {:style {:margin "0" :color "#cbd5e1" :fontSize "16px" :lineHeight "1.6"
               :maxWidth "800px"}}
   "A manifest names an application or research scope, then points to the exact "
   "concepts, use cases, capabilities, policies, benchmarks, and evidence rules "
   "that describe it. Validation checks the declared contract. It does not turn "
   "a defective design into a sound one."]])

^{:nextjournal.clerk/visibility {:code :fold :result :show}}
(clerk/md
 (str "## What is actually inside?\n\n"
      "Manifest V1 uses a small EDN envelope. The foundation example references the "
      "pinned concept catalogue by role, ID, schema, and root. The definitions stay "
      "in the catalogue; they are not copied into the manifest.\n\n"
      "```clojure\n"
      "{:manifest/schema :prf/manifest.v1\n"
      " :manifest/id :prf/foundation-concepts\n"
      " :manifest/version 1\n"
      " :manifest/profile :catalogue\n"
      " :manifest/refs\n"
      " [{:ref/role :concept-catalogue\n"
      "   :ref/id :prf/foundation-concepts\n"
      "   :ref/schema :prf/concept-catalogue.v1\n"
      "   :ref/root \"sha256:96b8e0d5d7a7dc71ad83100481475b7caadc5291fec274fc751dc6efc6b9ed10\"}]}\n"
      "```\n\n"
      "This is the checked-in draft example from `examples/manifests/foundation-concepts.edn`. "
      "The root shown is the locked catalogue root. Sealing computes a separate "
      "manifest root from the canonical manifest body. Catalogue root, manifest "
      "root, and any registry revision root identify different things."))

;; ## A concept reference does not redefine the concept

^{:nextjournal.clerk/visibility {:code :fold :result :show}}
(clerk/table
 {:head ["Reference field" "What it binds"]
  :rows [[":ref/role" "The artifact kind, such as :concept or :concept-catalogue."]
         [":ref/id" "The stable namespaced identity of that artifact."]
         [":ref/schema" "The registered definition contract used to interpret it."]
         [":ref/root" "The exact content identity expected by the resolver."]]})

^{:nextjournal.clerk/visibility {:code :fold :result :show}}
(clerk/md
 (str "A concept definition can carry explanatory material such as its summary, "
      "stakeholder question, related concepts, and failure modes. The manifest "
      "resolver checks that a concept reference matches the definition in the locked "
      "catalogue. That proves identity and resolvability, not that the concept is "
      "well-founded or suitable for a particular application."))

;; ## Can a manifest be defective?

^{:nextjournal.clerk/visibility {:code :fold :result :show}}
(clerk/table
 {:head ["Case" "What V1 establishes"]
  :rows [["Required reference missing, malformed root, or duplicate identity"
          "Structural validation rejects the manifest."]
         ["Reference root names a different artifact"
          "Resolution rejects the mismatch against the registered artifact."]
         ["All references resolve, but the chosen policy or design is unsound"
          "The manifest can still be structurally valid and sealed; semantic soundness is not automatic."]
         ["A defect is found after publication or qualification"
          "The original root remains an immutable identity; V1 has no built-in defect status or finding record."]]})

^{:nextjournal.clerk/visibility {:code :fold :result :show}}
(clerk/md
 (str "So yes: a manifest can describe a defective design while still being a valid "
      "manifest. ‘Valid’ means the supported structure and registered references "
      "check out. It does not mean ‘correct’, ‘safe’, ‘ratified’, or ‘authorized’.\n\n"
      "The V1 manifest schema has only schema, ID, version, profile, references, "
      "and root fields. It has no `:manifest/status :defective` field. The concept "
      "catalogue has its own concept lifecycle metadata; that is not a verdict on "
      "the manifest which references a concept. A defect should be recorded as a "
      "separate finding bound to the exact manifest root, or addressed in a new "
      "manifest version with a new root. V1 does not define a standard defect-finding "
      "artifact for that purpose."))

;; ## Status words answer different questions

^{:nextjournal.clerk/visibility {:code :fold :result :show}}
(clerk/table
 {:head ["Property" "Question answered"]
  :rows [["Defined" "Does a definition exist?"]
         ["Valid" "Does its structure and supported reference contract pass?"]
         ["Sealed" "Does it have a deterministic immutable root?"]
         ["Published" "Was the commitment written to a registry and read back?"]
         ["Ratified" "Was this exact subject accepted under an identified policy?"]
         ["Qualified" "Did the implementation pass the required examinations?"]
         ["Authorized" "Is a particular operation permitted?"]
         ["Executed" "Did the operation actually occur?"]
         ["Verified" "Was evidence independently examined within a stated scope?"]]})

^{:nextjournal.clerk/visibility {:code :fold :result :show}}
(clerk/md
 (str "These are separate properties. A successful `manifest verify` checks exact "
      "registered artifact resolution and composition compatibility for the supplied "
      "inputs. It does not establish execution, evidence truth, acceptance, publication, "
      "or authority. The bounded local application path recorded in Manifest V1 is "
      "synthetic research evidence; it does not establish source authenticity, payment, "
      "or operational authority."))

;; ## Reproduction and source

^{:nextjournal.clerk/visibility {:code :fold :result :show}}
(clerk/md
 (str "The canonical example and implementation live in the PRF framework checkout:\n\n"
      "- `examples/manifests/foundation-concepts.edn` — draft catalogue manifest.\n"
      "- `framework/src/resolver_sim/manifest/definition.clj` — canonical root and sealing.\n"
      "- `framework/src/resolver_sim/manifest/validation.clj` — structural and profile checks.\n"
      "- `framework/src/resolver_sim/manifest/adapters.clj` — registered artifact resolution.\n"
      "- `docs/specs/PRF_MANIFEST_V1.md` §12 — qualification scope and remaining limits.\n\n"
      "From the PRF checkout, the registered CLI provides `prf manifest show`, "
      "`validate`, `seal`, `verify`, `compare`, and `publish`. Use `verify` with the "
      "required artifact inputs for the manifest being examined. The checks apply to "
      "that exact input set; they should not be read as a general defect-free claim."))
