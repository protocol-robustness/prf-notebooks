^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true}
(ns notebooks.research-conclusion-therefore
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [nextjournal.clerk :as clerk]
            [resolver-sim.benchmark.research-conclusion :as conclusion]
            [resolver-sim.benchmark.research-theorem-outcome :as theorem]))

;; # X, therefore Y: a Research Conclusion You Can Check
;;
;; **In plain words:** A research conclusion in PRF is a small, fixed record. It
;; says what was established (X), the single inference step (*therefore*), what
;; follows (Y), what was not concluded, which tests remain open, and which
;; supporting theorems it rests on. Each part is part of the record's
;; fingerprint, so changing any of them changes the fingerprint. This notebook
;; builds one conclusion, then shows what the checks catch when it is edited,
;; overstated or withdrawn incorrectly.
;;
;; The X here is a fact the repository already verifies: the frozen two-row
;; largest-remainder vector from the independent-examination notebook.

;; ## 1. The fact being concluded (X)
;;
;; The frozen fixture records the request, the expected allocation and their
;; fingerprints. The conclusion will cite those fingerprints as its scope.

(def fixture
  (-> "data/reference-fixtures/portable-allocation-rounding-v1.edn"
      io/resource slurp edn/read-string))

(def expected (:expected fixture))
(def request-root (:request/hash expected))
(def allocation-root (:allocation/hash expected))

(def allocated
  (into {} (map (juxt :row/id :allocated)) (:allocations expected)))

(clerk/table
 {:head [:row :allocated-in-frozen-vector]
  :rows (mapv (fn [[row amount]] [(name row) amount]) (sort-by key allocated))
  :row-keys [:row :allocated-in-frozen-vector]})

;; ## 2. The supporting theorem
;;
;; A theorem outcome states the claim it entails, the premises it relies on
;; and its status. Here the premise is that the frozen vector recomputes to the
;; committed allocation root, which the examination notebook checks separately.

(def residual-theorem
  (theorem/build-theorem-outcome
   {:theorem/id :theorem/residual-to-canonical-first-row
    :theorem/type :claim-entailment
    :theorem/statement {:if {:claim :frozen-vector-recomputes}
                        :then {:claim :residual-goes-to-canonical-first-row}}
    :theorem/scope {:benchmark/content-root allocation-root
                    :model/root request-root}
    :theorem/premises [{:premise/id :frozen-vector-recomputes
                        :status :established
                        :evidence-hash allocation-root}]
    :theorem/inference {:rule :conjunctive-entailment}
    :theorem/conclusion {:status :supported-within-domain
                         :claim-id :residual-goes-to-canonical-first-row}
    :theorem/falsifiers [{:falsifier/id :tie-with-reversed-row-order
                          :status :not-observed}]
    :theorem/limitations [:two-rows-only]}))

(clerk/table
 {:head [:field :value]
  :rows [["theorem id" (name (:theorem/id residual-theorem))]
         ["status" (name (get-in residual-theorem [:theorem/conclusion :status]))]
         ["hash" (:theorem/hash residual-theorem)]]
  :row-keys [:field :value]})

;; ## 3. The conclusion: X, therefore Y
;;
;; `:conclusion/inference` is always `:therefore`. The status is `:qualified`
;; because the claim is limited to this vector. Qualifications state what is not
;; concluded, and falsifiers list tests that could still refute it.

(def therefore-conclusion
  (conclusion/build-conclusion
   {:conclusion/id :claim/residual-to-canonical-first-row
    :conclusion/premise
    {:x "In the frozen two-row largest-remainder vector, the leftover unit goes to the canonical first row."}
    :conclusion/result
    {:y (str "row/a receives " (allocated :row/a) " and row/b receives "
             (allocated :row/b) " from the same request.")}
    :conclusion/status :qualified
    :conclusion/scope {:cases 1
                       :request-root request-root
                       :allocation-root allocation-root}
    :conclusion/qualifications
    ["Applies only to this frozen two-row vector, not to a universal fairness claim."
     "Says nothing about deployed settlement or any token movement."]
    :conclusion/falsifiers
    [{:falsifier/id :mutated-result-table :status :not-observed}
     {:falsifier/id :tie-with-reversed-row-order :status :untested}]
    :conclusion/supporting-theorem-hashes [(:theorem/hash residual-theorem)]}))

(def conclusion-text
  (str "X: " (get-in therefore-conclusion [:conclusion/premise :x])
       "  Therefore  Y: " (get-in therefore-conclusion [:conclusion/result :y])))

(clerk/table
 {:head [:part-of-the-conclusion :what-it-commits-to]
  :rows [["Premise (X)" (get-in therefore-conclusion [:conclusion/premise :x])]
         ["Inference" ":therefore, always"]
         ["Result (Y)" (get-in therefore-conclusion [:conclusion/result :y])]
         ["Status" (name (:conclusion/status therefore-conclusion))]
         ["Scope" "one frozen vector, pinned by its request and allocation fingerprints"]
         ["Qualifications" (count (:conclusion/qualifications therefore-conclusion))]
         ["Falsifiers" (count (:conclusion/falsifiers therefore-conclusion))]
         ["Supporting theorems" (count (:conclusion/supporting-theorem-hashes therefore-conclusion))]
         ["Conclusion hash" (:conclusion/hash therefore-conclusion)]]
  :row-keys [:part-of-the-conclusion :what-it-commits-to]})

;; ## 4. Three things the checks do not accept
;;
;; The conclusion is only as good as its checks. Each case below changes one
;; part of the record and asks the validator what it thinks.

(defn- validation-of [c]
  (conclusion/validate-conclusion c))

(def edited-result
  (assoc-in therefore-conclusion [:conclusion/result :y]
            "row/a receives 2 and row/b receives 3."))

(def overstated
  ;; Built with :established status and neither qualifications nor scope.
  (conclusion/build-conclusion
   {:conclusion/id :claim/residual-to-canonical-first-row
    :conclusion/premise (:conclusion/premise therefore-conclusion)
    :conclusion/result (:conclusion/result therefore-conclusion)
    :conclusion/status :established
    :conclusion/scope {}}))

(def withdrawn-with-scope-rejected?
  (try
    (conclusion/build-conclusion
     {:conclusion/id :claim/withdrawn-example
      :conclusion/premise {:x "a claim that was later retracted"}
      :conclusion/result {:y "nothing follows"}
      :conclusion/status :withdrawn
      :conclusion/scope {:cases 1}})
    false
    (catch clojure.lang.ExceptionInfo _ true)))

(clerk/table
 {:head [:case :validator-says]
  :rows [["The record as built" (if (:valid? (validation-of therefore-conclusion)) "valid" "invalid")]
         ["Result text edited after the hash was fixed"
          (if (:valid? (validation-of edited-result)) "valid" (first (:errors (validation-of edited-result))))]
         ["Status raised to established with no qualifications"
          (if (:valid? (validation-of overstated)) "valid" (first (:errors (validation-of overstated))))]
         ["Withdrawn conclusion that still carries a scope"
          (if withdrawn-with-scope-rejected? "rejected at build time" "accepted")]]
  :row-keys [:case :validator-says]})

;; ## 5. Support is not method verification
;;
;; `qualify-conclusion` reports three separate dimensions: whether the record is
;; well formed, whether its supporting theorems resolve, and whether a method
;; verifier has confirmed the method. A valid hash is none of these. Here the
;; theorem is supplied but no method verifier is, so the research status stays
;; unverified.

(def theorems-by-hash
  {(:theorem/hash residual-theorem) residual-theorem})

(def resolver (fn [h] (get theorems-by-hash h)))

(def with-theorem
  (conclusion/qualify-conclusion therefore-conclusion resolver))

(def without-theorem
  (conclusion/qualify-conclusion therefore-conclusion (fn [_] nil)))

(clerk/table
 {:head [:dimension :with-theorem-resolved :theorem-not-resolvable]
  :rows [["structure" (name (:structure-status with-theorem)) (name (:structure-status without-theorem))]
         ["supporting theorems" (name (:support-status with-theorem)) (name (:support-status without-theorem))]
         ["method" (name (:method-status with-theorem)) (name (:method-status without-theorem))]
         ["research status" (name (:research-status with-theorem)) (name (:research-status without-theorem))]]
  :row-keys [:dimension :with-theorem-resolved :theorem-not-resolvable]})

;; ## 6. Checks

(def checks
  {:conclusion-is-valid (:valid? (validation-of therefore-conclusion))
   :theorem-is-valid (:valid? (theorem/validate-theorem-outcome residual-theorem))
   :theorem-resolves-and-recomputes
   (:valid? (conclusion/verify-conclusion-support therefore-conclusion resolver))
   :edited-result-is-caught (not (:valid? (validation-of edited-result)))
   :overstatement-is-caught (not (:valid? (validation-of overstated)))
   :withdrawn-scope-is-rejected withdrawn-with-scope-rejected?
   :support-alone-does-not-verify-the-method
   (and (= :verified (:support-status with-theorem))
        (= :unverified-method (:research-status with-theorem)))})

(clerk/table
 {:head [:check :holds]
  :rows (map (fn [[check holds?]] [(name check) (if holds? "PASS" "FAIL")])
             checks)
  :row-keys [:check :holds]})

(when-not (every? true? (vals checks))
  (throw (ex-info "Research conclusion examination failed"
                  {:checks checks
                   :validation (validation-of therefore-conclusion)
                   :support (conclusion/verify-conclusion-support therefore-conclusion resolver)})))

(clerk/html
 [:section
  [:h2 "The conclusion, in one line"]
  [:p conclusion-text]
  [:h2 "What this does not establish"]
  [:ul
   [:li "The conclusion is a record of a bounded claim. Its hash shows the record has not changed; it does not show the claim is true beyond the vector."]
   [:li "The supporting theorem here is built by this notebook for illustration. A real one needs its own method verifier before the research status can rise above unverified."]
   [:li "Qualifications and falsifiers are part of the record. Untested falsifiers mean the conclusion is still open to challenge."]]])
