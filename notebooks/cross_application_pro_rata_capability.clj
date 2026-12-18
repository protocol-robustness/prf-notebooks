^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full}
(ns notebooks.cross-application-pro-rata-capability
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [nextjournal.clerk :as clerk]
            [resolver-sim.demos.liquidity-shortfall.scenario :as financial]
            [resolver-sim.pro-rata.allocation :as allocation]
            [resolver-sim.research.shortfall-pilot :as research]))

;; # One Pro-Rata Capability Across Applications
;;
;; **In plain words:** Runs one pro-rata capability on a financial example and
;; a research example, on the pinned host. The Sew adapter is described but not
;; loaded, because its pinned core revision does not match the host.
;;
;;
;; Financial and research paths execute under the pinned notebook host. The
;; Sew adapter has a separately pinned package test, but its declared PRF-core
;; revision conflicts with this host lock, so it is not loaded here.

(def capability-fixture
  (-> "data/reference-fixtures/cross-application-capability-v1.edn"
      io/resource slurp edn/read-string))

(def financial-result (financial/run-allocation))

(def research-request
  {:schema-version "pro-rata-allocation-request.v1"
   :mechanism/version 1
   :allocation/id :notebook/research-capability-comparison
   :available 7
   :rows [{:row/id :researcher/alice
           :obligation/id :obligation/alice
           :requested 5 :weight 5}
          {:row/id :researcher/bob
           :obligation/id :obligation/bob
           :requested 3 :weight 3}
          {:row/id :researcher/cara
           :obligation/id :obligation/cara
           :requested 2 :weight 2}]
   :rounding-policy :largest-remainder
   :tie-break-policy :canonical-row-id
   :redistribution-policy :unallocated})

(def research-floor-request (assoc research-request :rounding-policy :floor))
(def research-comparison
  (research/execute-comparison [research-request research-floor-request]))

(def application-results
  {:financial
   {:allocation/root (:allocation/hash financial-result)
    :allocated-total (:allocated-total financial-result)
    :rows (mapv (juxt :row/id :allocated) (:rows financial-result))}
   :research
   {:comparison/root (:artifact/root research-comparison)
    :maximum-row-difference (:value research-comparison)
    :largest-remainder
    (mapv (juxt :row/id :allocated) (get-in research-comparison [:results 0 :rows]))
    :floor
    (mapv (juxt :row/id :allocated) (get-in research-comparison [:results 1 :rows]))}})

(def checks
  {:fixture-is-candidate
   (= :candidate (:fixture/status capability-fixture))
   :financial-result-has-valid-allocation-hash
   (allocation/allocation-hash-valid? financial-result)
   :financial-result-reconciles
   (= 70 (:allocated-total financial-result))
   :research-comparison-recomputes
   (= research-comparison (research/execute-comparison
                           (:requests research-comparison)))
   :research-policy-change-is-visible
   (pos? (:value research-comparison))
   :sew-source-evidence-is-explicitly-separate
   (and (= :not-compatible-with-sew-declared-prf-core
           (get-in capability-fixture
                   [:applications 2 :standard-host-runtime-status]))
        (false? (get-in capability-fixture
                        [:boundaries :sew-hosted-runtime-qualified?])))})

(when-not (every? true? (vals checks))
  (throw (ex-info "Cross-application capability example failed"
                  {:checks checks :results application-results})))

(clerk/table
 {:head [:application :demonstration :result]
  :rows [["Financial shortfall" "Pinned host scenario allocates 70 against 100 requested"
          (pr-str (get application-results :financial))]
         ["Research pilot" "Same allocator recomputes largest-remainder and floor policies"
          (pr-str (get application-results :research))]
         ["Sew slash economics" "Separate pinned package adapter test: 6 tests / 35 assertions"
          "Passes under Sew package pin; not loaded by this notebook runtime"]]})

(clerk/table
 {:head [:check :result]
  :rows (mapv (fn [[check passed?]] [(name check) (if passed? "PASS" "FAIL")])
              checks)})

(clerk/html
 [:section
  [:h2 "What is shared"]
  [:p "These examples share PRF's versioned allocation machinery for canonical request handling, allocation and result validation. The applications retain their own policy inputs, identities, obligations and evidence. Sharing an allocator does not make those application semantics interchangeable."]
  [:h2 "Evidence boundary"]
  [:p "The financial and research examples execute against the pinned PRF host. The Sew adapter and its passing tests are source-pinned records from a separate package checkout with a different PRF-core revision. The current notebook runtime does not qualify loading that adapter. This is an architectural reuse example, not an integrated or release-qualified Sew runtime."]])
