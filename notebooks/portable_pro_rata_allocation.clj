^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full}
(ns notebooks.portable-pro-rata-allocation
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [nextjournal.clerk :as clerk]
            [prf.pro-rata.api :as allocation]))

;; # Portable Pro-Rata Allocation
;;
;; **In plain words:** Calls the pro-rata allocation package directly on
;; illustrative request data, and shows the result and its validation. It needs
;; no PRF host checkout.
;;
;;
;; This notebook calls the extracted `prf-pro-rata-allocation` API directly.
;; The request below is illustrative notebook data, not a copied normative
;; fixture. Arithmetic, canonical ordering, result construction and validation
;; come from the pinned package; no PRF integration checkout or Sew runtime is
;; needed.

(def request
  {:schema-version "pro-rata-allocation-request.v1"
   :mechanism/version 1
   :allocation/id :notebooks/capped-redistribution-example
   :available 101N
   :rows [{:row/id :provider/alice
           :obligation/id :obligation/alice
           :requested 80N
           :weight 2N
           :cap 50N}
          {:row/id :provider/bob
           :obligation/id :obligation/bob
           :requested 60N
           :weight 1N
           :cap 60N}]
   :rounding-policy :largest-remainder
   :tie-break-policy :canonical-row-id
   :redistribution-policy :redistribute-cap-excess})

(def result (allocation/allocate request))
(def reordered-result (allocation/allocate (update request :rows #(vec (reverse %)))))
(def verified? (allocation/verify-result request result))

(def tampered-result
  (update-in result [:rows 0 :allocated] inc))
(def tampering-rejected?
  (try
    (allocation/verify-result request tampered-result)
    false
    (catch clojure.lang.ExceptionInfo _ true)))

(def checks
  {:package-result-self-verifies verified?
   :canonical-request-order-preserves-result-root
   (= (:allocation/hash result) (:allocation/hash reordered-result))
   :mutated-result-is-rejected tampering-rejected?})

(when-not (every? true? (vals checks))
  (throw (ex-info "Portable allocation package example failed"
                  {:checks checks
                   :result result
                   :reordered-result reordered-result})))

(clerk/table
 {:head [:participant :requested :weight :cap :allocated :unmet]
  :rows (mapv (fn [{:keys [row/id requested weight cap allocated unmet]}]
                [id requested weight cap allocated unmet])
              (:rows result))
  :row-keys [:participant :requested :weight :cap :allocated :unmet]})

(clerk/table
 {:head [:check :result]
  :rows (map (fn [[check passed?]] [(name check) (if passed? "PASS" "FAIL")])
             checks)})

(clerk/html
 [:section
  [:h2 "What the package supplies"]
  [:p "The extracted allocation package owns this request profile's rounding, tie-breaking, cap redistribution, canonical result and validation behavior. This example asks for no second allocator inside Solidity or the notebook repository."]
  [:h2 "Scope"]
  [:p "The participants and values are illustrative. The result is a local package computation, not an on-chain allocation, beneficiary entitlement, funded liability or settlement qualification."]])
