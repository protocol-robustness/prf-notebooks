^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true}
(ns notebooks.over-withdrawal-forensic
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [nextjournal.clerk :as clerk]
            [prf.pro-rata.api :as allocation]))

;; # Over-Withdrawal Forensic Examination
;;
;; **In plain words:** A shortfall pays out only what the pool can cover. Here a
;; withdrawal ledger seems to show one participant being paid more than their
;; share, so this notebook rebuilds the shares, replays the ledger against
;; them, and measures the excess. It shows the ledger's payouts, the rule that
;; should have refused the extra payment, and how much the pool is short as a
;; result.
;;
;; **The case is constructed.** The participants, amounts and ledger below are
;; teaching data written for this notebook, not a real incident or a real
;; claimant's report. The entitlements come from the pinned portable allocation
;; package; the ledger is this notebook's own record.

;; ## 1. Rebuild each participant's entitlement
;;
;; The shortfall request: a pool of 70 units against claims of 100 units, split
;; by weight with the largest-remainder rounding. The package computes the
;; allocation and verifies its own result.

(def request
  {:schema-version "pro-rata-allocation-request.v1"
   :mechanism/version 1
   :allocation/id :notebooks/over-withdrawal-forensic
   :available 70N
   :rows [{:row/id :participant/alice :obligation/id :obligation/alice
           :requested 40N :weight 4N :cap 40N}
          {:row/id :participant/bob :obligation/id :obligation/bob
           :requested 35N :weight 3N :cap 35N}
          {:row/id :participant/carol :obligation/id :obligation/carol
           :requested 25N :weight 2N :cap 25N}]
   :rounding-policy :largest-remainder
   :tie-break-policy :canonical-row-id
   :redistribution-policy :redistribute-cap-excess})

(def result (allocation/allocate request))
(def entitlements
  (into {} (map (juxt :row/id :allocated)) (:rows result)))
(def available (:available request))

(clerk/table
 {:head [:participant :requested :entitlement]
  :rows (mapv (fn [{:keys [row/id requested]}]
                [(name id) requested (get entitlements id)])
              (:rows request))
  :row-keys [:participant :requested :entitlement]})

;; ## 2. The withdrawal ledger
;;
;; Four payouts, in the order the operator recorded them. Each has an operation
;; identifier, so a repeated payment can be told apart from a new one.

(def ledger
  [{:op-id "op-01" :beneficiary :participant/alice :amount 31N :recorded :paid}
   {:op-id "op-02" :beneficiary :participant/bob :amount 23N :recorded :paid}
   {:op-id "op-03" :beneficiary :participant/carol :amount 16N :recorded :paid}
   {:op-id "op-04" :beneficiary :participant/carol :amount 16N :recorded :paid}])

;; ## 3. Replay the ledger against the rule
;;
;; The rule refuses a payout that repeats an admitted operation identifier, that
;; takes a participant past their entitlement, or that exhausts the pool. Each
;; event is checked in order, and only admitted payouts count towards later
;; checks.

(defn- replay
  "Apply the admission rule to each ledger event in order and return the events
  with a verdict. Only admitted payouts consume an operation identifier, count
  towards a participant's total, or reduce the pool."
  [events entitlements available]
  (loop [remaining events
         seen #{}
         paid {}
         pool 0N
         verdicts []]
    (if-let [{:keys [op-id beneficiary amount] :as event} (first remaining)]
      (let [already (get paid beneficiary 0N)
            verdict (cond
                      (contains? seen op-id) :refused-duplicate
                      (> (+ already amount) (get entitlements beneficiary 0N))
                      :refused-over-entitlement
                      (> (+ pool amount) available) :refused-pool-exhausted
                      :else :admitted)
            admitted? (= :admitted verdict)]
        (recur (rest remaining)
               (cond-> seen admitted? (conj op-id))
               (cond-> paid admitted? (update beneficiary (fnil + 0N) amount))
               (cond-> pool admitted? (+ amount))
               (conj verdicts (assoc event :verdict verdict))))
      verdicts)))

(def replayed (replay ledger entitlements available))

(clerk/table
 {:head [:operation :participant :amount :recorded :rule-verdict]
  :rows (mapv (fn [{:keys [op-id beneficiary amount recorded verdict]}]
                [op-id (name beneficiary) amount (name recorded) (name verdict)])
              replayed)
  :row-keys [:operation :participant :amount :recorded :rule-verdict]})

;; ## 4. Measure the excess and the pool shortfall

(def recorded-by-party
  (reduce (fn [totals {:keys [beneficiary amount]}]
            (update totals beneficiary (fnil + 0N) amount))
          {}
          ledger))

(def excess-by-party
  (into {}
        (map (fn [[party paid]]
               [party (max 0N (- paid (get entitlements party 0N)))]))
        recorded-by-party))

(def recorded-total (reduce + 0N (map :amount ledger)))
(def unbacked-payout (- recorded-total available))

(clerk/table
 {:head [:participant :entitlement :recorded :excess]
  :rows (mapv (fn [[party paid]]
                [(name party) (get entitlements party 0N) paid
                 (get excess-by-party party 0N)])
              (sort-by (comp str key) recorded-by-party))
  :row-keys [:participant :entitlement :recorded :excess]})

;; ## 5. Checks
;;
;; The notebook stops if any check fails, so the findings below rest on the
;; checks passing.

(def checks
  {:entitlements-reproduce-from-the-package
   (and (allocation/verify-result request result)
        (= available (reduce + 0N (vals entitlements))))
   :first-three-payouts-are-admitted
   (every? #(= :admitted (:verdict %)) (take 3 replayed))
   :replay-refuses-the-second-carol-payout
   (= :refused-over-entitlement (:verdict (nth replayed 3)))
   :no-operation-identifier-is-repeated
   (= (count ledger) (count (distinct (map :op-id ledger))))
   :excess-equals-the-pool-shortfall
   (= unbacked-payout (reduce + 0N (vals excess-by-party)))})

(clerk/table
 {:head [:check :holds]
  :rows (map (fn [[check holds?]] [(name check) (if holds? "PASS" "FAIL")])
             checks)
  :row-keys [:check :holds]})

(when-not (every? true? (vals checks))
  (throw (ex-info "Over-withdrawal examination failed"
                  {:checks checks
                   :entitlements entitlements
                   :replayed replayed})))

;; ## 6. Finding

(def finding
  (let [carol :participant/carol]
    (str (name carol) " received " (recorded-by-party carol)
         " units against an entitlement of " (entitlements carol)
         ". The second payout (op-04) is refused by the rule. Recorded payouts total "
         recorded-total " against a pool of " available
         ", so the pool is " unbacked-payout
         " units short, the same as the excess.")))

(clerk/html
 [:section
  [:h2 "Finding"]
  [:p finding]
  [:h2 "What this does not establish"]
  [:p "The ledger is this notebook's own constructed record. It does not show who authorised op-04, whether it was a retry, or whether a real account was debited. The refusal rule is the one stated here; the pinned evidence has a test named test_RejectOverWithdrawalAndDuplicateConsumption, which is referenced but not executed in this notebook. The entitlements are a local package computation, not an on-chain allocation or a funded liability."]
  [:h2 "Questions for an investigation"]
  [:ul
   [:li "Which system wrote op-04, and was its operation identifier new or a re-submission?"]
   [:li "Was the pool balance at the time of op-04 enough to cover it, or was the shortfall created by it?"]
   [:li "Does the operator's ledger match the on-chain transfers, if there are any?"]]])
