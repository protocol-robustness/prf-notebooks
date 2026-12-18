^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full}
(ns notebooks.independently-examine-allocation
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [nextjournal.clerk :as clerk]
            [resolver-sim.pro-rata-contract.contract :as portable-contract]
            [resolver-sim.benchmark.research-conclusion :as conclusion]
            [resolver-sim.benchmark.researcher-position :as position]))

;; # Can We Reproduce This Pro-Rata Allocation?
;;
;; **In plain words:** Checks whether a published pro-rata allocation can be
;; reproduced. It recomputes the frozen result, repeats it with the input rows
;; reversed, and tests a deliberately altered table that should be rejected.
;;
;;
;; This examination starts from the portable allocation package's frozen
;; largest-remainder vector. It checks the exact request and result, repeats
;; the computation with input rows reordered, and tests a deliberately swapped
;; result table as a challenge case. The challenge is a constructed negative
;; test, not a report from a real researcher.

;; Path to the frozen allocation vector.
(def vector-path "data/reference-fixtures/portable-allocation-rounding-v1.edn")
;; The pinned revision of the allocation package.
(def allocation-package-revision
  "cf38de1ea4ef03654ee3de8bead56c32ef078b10")
;; Load the frozen vector: the request and the expected result.
(def allocation-vector
  (-> vector-path io/resource slurp edn/read-string))
;; The request from that vector.
(def request (:request allocation-vector))
(def expected (:expected allocation-vector))

;; Turn a result into a list of (row, amount) pairs.
(defn- result-rows [result]
  (mapv (juxt :row/id :allocated) (:rows result)))

;; The expected (row, amount) pairs from the frozen result.
(def expected-rows
  (mapv (juxt :row/id :allocated) (:allocations expected)))

;; Recompute the allocation from the request, using the PRF contract implementation.
(def observed (portable-contract/allocate request))
;; The same request with its rows in reverse order.
(def reordered-request (update request :rows #(vec (reverse %))))
;; Recompute the allocation from the reversed request.
(def reordered-observed (portable-contract/allocate reordered-request))

;; The recomputed (row, amount) pairs for the original and reversed requests.
(def observed-rows (result-rows observed))
(def reordered-rows (result-rows reordered-observed))
;; True when the recomputed hash, rows, total and residual match the expected result.
(def result-matches?
  (and (= (:allocation/hash expected) (:allocation/hash observed))
       (= expected-rows observed-rows)
       (= (:allocated-total expected) (:allocated-total observed))
       (= (:unallocated-residual expected) (:unallocated-residual observed))))
;; True when reversing the input rows leaves the result and its hash unchanged.
(def row-order-invariant?
  (and (= observed-rows reordered-rows)
       (= (:allocation/hash observed) (:allocation/hash reordered-observed))))

;; A deliberately wrong result table: every amount is changed.
(def challenged-rows
  (mapv (fn [[row-id amount]]
          [row-id (- 5N amount)])
        expected-rows))
;; True if the wrong table would match the recomputation. It should not.
(def challenge-reproduced?
  (= challenged-rows observed-rows))

;; The request's hash, used as the content root for the positions below.
(def content-root (str "sha256:" (:request/hash expected)))
;; The claim being examined: this exact small request gets this exact result, and nothing wider.
(def allocation-conclusion
  (conclusion/build-conclusion
   {:conclusion/id :claim/portable-pro-rata-rounding
    :conclusion/premise
    {:x "For this exact two-row request, largest-remainder rounding awards the residual unit to the canonical first row."}
    :conclusion/result
    {:y "The committed result is row/a = 3 and row/b = 2, with total 5 and no residual."}
    :conclusion/status :qualified
    :conclusion/scope {:cases 1
                       :request-root (:request/hash expected)
                       :allocation-root (:allocation/hash expected)
                       :profile (:contract/version allocation-vector)}
    :conclusion/qualifications
    ["This establishes only the frozen vector's result under its declared profile; it does not establish a universal fairness claim or deployed settlement behavior."]
    :conclusion/falsifiers [{:falsifier/id :mutated-result-table
                             :status :not-observed}]}))

;; Build an illustrative researcher position on the claim.
(defn- researcher-position [researcher-id reproduction target-status rationale]
  (position/build-position
   {:benchmark/content-root content-root
    :researcher/id researcher-id
    :outcome-hash (:allocation/hash observed)
    :dimensions {:reproduction {:status reproduction}}
    :position/targets [{:kind :conclusion
                        :id :claim/portable-pro-rata-rounding
                        :hash (:conclusion/hash allocation-conclusion)
                        :status target-status
                        :rationale rationale}]}))

;; Two supporting reproductions and one challenge.
(def positions
  [(researcher-position :reproducer-original :reproduced :supported
                        "Fresh execution matches the frozen result rows and total.")
   (researcher-position :reproducer-reordered :reproduced :supported
                        "Reordered request rows produce the same canonical result root.")
   (researcher-position :mutated-table-challenge :unable-to-reproduce :challenged
                        "The deliberately swapped result table does not match the recomputed allocation.")])

;; The checks that must hold for the examination to pass.
(def checks
  {:frozen-result-matches? result-matches?
   :input-row-order-does-not-change-result-root row-order-invariant?
   :mutated-result-table-is-not-reproducible? (not challenge-reproduced?)
   :illustrative-position-records-valid?
   (every? position/position-valid? positions)
   :positions-bind-the-same-conclusion?
   (every? #(= (:conclusion/hash allocation-conclusion)
               (:hash (position/find-target % :conclusion
                                            :claim/portable-pro-rata-rounding)))
           positions)})

;; Stop the notebook if any check fails.
(when-not (every? true? (vals checks))
  (throw (ex-info "Independent allocation examination failed"
                  {:checks checks
                   :expected expected-rows
                   :observed observed-rows
                   :reordered reordered-rows
                   :challenge challenged-rows})))

(clerk/table
 {:head [:source :package-revision :profile :request-root :expected-allocation-root :observed-root]
  :rows [[vector-path allocation-package-revision (:contract/version allocation-vector)
          (:request/hash expected) (:allocation/hash expected)
          (:allocation/hash observed)]]
  :row-keys [:source :package-revision :profile :request-root :expected-allocation-root :observed-root]})

(clerk/table
 {:head [:row :expected :recomputed :reordered-recomputation :mutated-challenge]
  :rows (mapv (fn [[[row-id expected-amount] [_ observed-amount] [_ reordered-amount]
                   [_ challenged-amount]]]
                [row-id expected-amount observed-amount reordered-amount challenged-amount])
              (map vector expected-rows observed-rows reordered-rows challenged-rows))
  :row-keys [:row :expected :recomputed :reordered-recomputation :mutated-challenge]})

(clerk/table
 {:head [:illustrative-researcher :reproduction :position-on-claim :finding]
  :rows (mapv (fn [entry]
                [(:researcher/id entry)
                 (position/dimension-status entry :reproduction)
                 (position/target-status entry :conclusion
                                         :claim/portable-pro-rata-rounding)
                 (:rationale (position/find-target
                              entry :conclusion :claim/portable-pro-rata-rounding))])
              positions)})

(clerk/table
 {:head [:check :holds]
  :rows (map (fn [[check holds?]] [(name check) holds?]) checks)})

(clerk/html
 [:section
  [:h2 "What this examination establishes"]
  [:p "The source vector is the pinned portable allocation package's canonical fixture. The notebook executes the PRF host's portable Clojure contract implementation and compares every executable row, total, residual and result root. The separate Rust conformance test at the pinned allocation-package revision checks the same frozen allocation root. Reproduce it from a checkout of that exact package revision with: cargo test --manifest-path rust/Cargo.toml result_roots_match_frozen_allocation_vectors -- --nocapture."]
  [:h2 "Scope and independence"]
  [:p "The two supporting positions are reproducible executions through the same authoritative Clojure implementation, not independent researcher attestations. The challenge is an explicit mutation test, not a live disagreement. Cross-language conformance is separately evidenced by the pinned Rust test. No real-world independence, governance approval, universal fairness, token movement or deployed settlement is claimed."]])
