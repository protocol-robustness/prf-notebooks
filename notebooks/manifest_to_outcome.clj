^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true}
(ns notebooks.manifest-to-outcome
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [nextjournal.clerk :as clerk]
            [resolver-sim.allocation.kernel :as allocation-kernel]
            [resolver-sim.allocation.vectors :as allocation-vectors]
            [resolver-sim.manifest.adapters :as manifest-adapters]
            [resolver-sim.manifest.definition :as manifest-definition]
            [resolver-sim.use-cases.registry :as use-cases])
  (:import [java.security MessageDigest]))

;; # From Manifest to Outcome
;;
;; **In plain words:** Follows the pro-rata use-case definition from the pinned
;; concept manifest to a named allocation vector. The verifier checks
;; identities but does not execute the application's capabilities.
;;
;;
;; Inspect the pinned PRF concept-catalogue manifest, then follow the actual
;; pro-rata use-case definition to a named allocation-kernel vector. The host
;; has an application-binding verifier, but the pinned examples do not include
;; an application-profile manifest for this use case. The verifier checks
;; identities and invocation roots; it does not execute capabilities.

(defn- host-resource [path]
  (or (io/resource path)
      (let [file (io/file path)]
        (when (.isFile file) file))
      (throw (ex-info "Pinned PRF host resource is missing"
                      {:resource/path path}))))

(def catalogue-manifest
  (-> (edn/read-string (slurp (host-resource "examples/manifests/foundation-concepts.edn")))
      manifest-definition/build-manifest))

(def reference-fixture
  (-> "data/reference-fixtures/manifest-application-v1.edn"
      io/resource
      slurp
      edn/read-string))

(defn- sha256-host-resource [path]
  (with-open [input (io/input-stream (host-resource path))]
    (let [digest (.digest (MessageDigest/getInstance "SHA-256")
                          (.readAllBytes input))]
      (apply str (map #(format "%02x" (bit-and 0xff %)) digest)))))

(def source-artifact-checks
  (mapv (fn [{:keys [artifact/id path sha256]}]
          (let [observed (sha256-host-resource path)]
            {:artifact/id id
             :path path
             :expected sha256
             :observed observed
             :matches? (= sha256 observed)}))
        (get-in reference-fixture [:source :artifacts])))

(when-not (every? :matches? source-artifact-checks)
  (throw (ex-info "Pinned manifest-application fixture artifact mismatch"
                  {:checks source-artifact-checks})))

(def foundation-catalogue (manifest-adapters/load-foundation-catalogue))
(def catalogue-resolution
  (manifest-adapters/resolve-foundation-catalogue
   foundation-catalogue (first (:manifest/refs catalogue-manifest))))

(def use-case-registry
  (use-cases/load-use-case-registry
   (.getAbsolutePath
    (io/file (host-resource "examples/use-cases/pro-rata-allocation/registry.edn")))))
(def pro-rata-use-case (first (:use-cases use-case-registry)))
(def use-case-root (use-cases/definition-root pro-rata-use-case))

(defn- vector-by-id [id]
  (or (some #(when (= id (:vector_id %)) %) (allocation-vectors/all-vectors))
      (throw (ex-info "Expected pinned allocation vector is missing" {:vector/id id}))))

(defn- execute-vector [vector]
  (let [result (allocation-kernel/run-kernel (:input vector))
        public-values (allocation-vectors/public-value-projection result)]
    {:vector/id (:vector_id vector)
     :expected (:expected vector)
     :observed public-values
     :matches-vector? (= (:expected vector) public-values)
     :status (:result/status result)
     :selected-outcome (:selected-outcome-id result)
     :total-allocated (:total-allocated result)
     :residual-capacity (:residual-capacity result)}))

(def happy-vector (vector-by-id "a-vs-b-plus-c-happy-path"))
(def proportionality-variation (vector-by-id "a-vs-b-plus-c-proportionality-failure"))
(def happy-result (execute-vector happy-vector))
(def variation-result (execute-vector proportionality-variation))
(def baseline-input (:input happy-vector))
(def variation-input (:input proportionality-variation))
(def controlled-input-comparison
  {:only-proposed-rates-changed?
   (= (dissoc baseline-input "proposed-rates" "committed")
      (dissoc variation-input "proposed-rates" "committed"))
   :baseline-result-root (get-in baseline-input ["committed" "result-root"])
   :variation-result-root (get-in variation-input ["committed" "result-root"])
   :baseline-rates (get baseline-input "proposed-rates")
   :variation-rates (get variation-input "proposed-rates")})

(when-not (:only-proposed-rates-changed? controlled-input-comparison)
  (throw (ex-info "The controlled allocation variation changed unrelated inputs"
                  {:comparison controlled-input-comparison})))

(clerk/table
 {:head [:definition :value]
  :rows [["Manifest schema" (:manifest/schema catalogue-manifest)]
         ["Manifest profile" (:manifest/profile catalogue-manifest)]
         ["Manifest identity" (:manifest/id catalogue-manifest)]
         ["Manifest root" (:manifest/root catalogue-manifest)]
         ["Reference fixture" (:fixture/id reference-fixture)]
         ["Pinned source artifacts" (count source-artifact-checks)]
         ["All source digests match" (every? :matches? source-artifact-checks)]
         ["Resolved catalogue" (:ref/id catalogue-resolution)]
         ["Catalogue compatibility" (:compatibility/status catalogue-resolution)]
         ["Separate use-case" (:concept/id pro-rata-use-case)]
         ["Use-case root" use-case-root]
         ["Use-case support" (:concept/support-status pro-rata-use-case)]]
  :row-keys [:definition :value]})

(clerk/table
 {:head [:artifact :source-revision :path :sha256 :verified]
  :rows (mapv (fn [{:keys [artifact/id path expected matches?]}]
                [id (get-in reference-fixture [:source :revision]) path expected matches?])
              source-artifact-checks)
  :row-keys [:artifact :source-revision :path :sha256 :verified]})

(clerk/table
 {:head [:case :input-claimants :status :selected-outcome :allocated :residual
         :matches-pinned-vector]
  :rows [["Named happy path"
          (count (get-in happy-vector [:input "claimants"]))
          (:status happy-result)
          (:selected-outcome happy-result)
          (:total-allocated happy-result)
          (:residual-capacity happy-result)
          (:matches-vector? happy-result)]
         ["Proportionality failure"
          (count (get-in proportionality-variation [:input "claimants"]))
          (:status variation-result)
          (:selected-outcome variation-result)
          (:total-allocated variation-result)
          (:residual-capacity variation-result)
          (:matches-vector? variation-result)]]
  :row-keys [:case :input-claimants :status :selected-outcome :allocated :residual
             :matches-pinned-vector]})

(clerk/table
 {:head [:input :baseline :controlled-variation :comparison]
  :rows [["Proposed outcome rates"
          (pr-str (:baseline-rates controlled-input-comparison))
          (pr-str (:variation-rates controlled-input-comparison))
          "changed"]
         ["Claimant population"
          (count (get baseline-input "claimants"))
          (count (get variation-input "claimants"))
          "held fixed"]
         ["Capacity"
          (get baseline-input "capacity")
          (get variation-input "capacity")
          "held fixed"]
         ["Authoritative randomness"
          (get baseline-input "authoritative-randomness")
          (get variation-input "authoritative-randomness")
          "held fixed"]
         ["Committed result root"
          (:baseline-result-root controlled-input-comparison)
          (:variation-result-root controlled-input-comparison)
          "regenerated from the changed rates"]]
  :row-keys [:input :baseline :controlled-variation :comparison]})

(clerk/table
 {:head [:outcome :proposed-rate]
  :rows (mapv (fn [rate] [(:outcome-id rate)
                         (str (:numerator rate) "/" (:denominator rate))])
              (get-in proportionality-variation [:input "proposed-rates"]))
  :row-keys [:outcome :proposed-rate]})

(clerk/html
 [:section
  [:h2 "What the current artifacts establish"]
  [:p "The catalogue manifest is a real, rooted PRF Manifest V1 artifact and resolves against the locked foundation catalogue. The shared reference fixture pins and verifies the relevant manifest, use-case, application-binding verifier, vector-generator and allocation-kernel source files. The pro-rata use-case is a separate pinned definition. Its named happy-path and proportionality-failure vectors execute through the PRF allocation kernel and reproduce their committed public-value projections."]
  [:p "The controlled comparison changes only the proposed outcome rates, from 1/2 and 1/2 to 1/4 and 3/4. The claimant population, capacity and authoritative randomness stay fixed. The scenario's committed roots are dependent values and are regenerated for the changed input; the notebook checks the fixed-input invariant before rendering the comparison."]
  [:h2 "The connection that is not established"]
  [:p "The catalogue manifest does not reference this use-case. The pinned host has an application-binding verifier, but the pinned examples do not provide an application-profile manifest and binding artifact for this use case. That verifier checks manifest closure, use-case identity, capability descriptors and invocation-root continuity; it does not execute capabilities or authenticate evidence origin. The use-case marks itself illustrative and partially supported, and its generic sequence is not executed by a manifest runner. This notebook therefore demonstrates real definitions and executable outcomes separately, not an end-to-end manifest-authorized application."]
  [:p {:style {:color "#64748b"}}
   "A matching vector proves local reproduction of the vector's public values. It does not establish independent verification, proof admission, authority, or settlement."]])
