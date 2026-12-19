^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true}
(ns notebooks.withdrawal-policy-comparison
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.simulation :as simulation]
            [resolver-sim.research.withdrawal :as withdrawal]))

;; # When liquidity is short, does claim order decide who gets paid?
;;
;; **In plain words:** Shows that under a shortfall, first-come-first-served
;; payouts depend on who claims first, while pro-rata payouts do not. It runs
;; all six claim orders on one reference case; amounts are synthetic.
;;
;;
;; This notebook runs the pinned Economic and Assurance Simulation withdrawal
;; model. It compares first-come-first-served outcomes across every claimant
;; ordering with the model's protected pro-rata allocation for the same case.
;; All amounts are synthetic integer units; this model does not move funds or
;; represent a deployed settlement.

;; Load the reference case: the claims, the available cash and the restricted cash.
(def case-input withdrawal/reference-case)
;; Run the model for every order in which the claims could be paid.
(def order-comparisons (withdrawal/all-orders case-input))
;; The claim order declared in the reference case.
(def baseline-order (mapv :owner (:claims case-input)))
;; The pro-rata allocation for the same case, which does not depend on claim order.
(def protected (withdrawal/protected-allocation case-input))

;; The model calls the comparison result :protected. This presentation-only
;; projection names its role as the alternative policy without changing output.
(def comparison-projections
  (mapv (fn [comparison]
          (-> comparison
              (assoc :alternative (:protected comparison))
              (update :accounting
                      (fn [accounting]
                        (assoc accounting :alternative (:protected accounting))))))
        order-comparisons))

;; Look up one participant's payment in an allocation.
(defn- paid [allocation owner]
  (get-in allocation [:rows owner :paid]))

;; Find the comparison that used the declared claim order.
(def baseline-comparison
  (some #(when (= baseline-order (:order %)) %) order-comparisons))

;; Find the participant who loses most between the declared order and their worst order.
(def adversarial-target
  (reduce (fn [best candidate]
            (if (> (:baseline-loss candidate) (:baseline-loss best)) candidate best))
          (map (fn [{:keys [owner]}]
                 (let [baseline-payment (paid (:baseline baseline-comparison) owner)
                       worst-payment (apply min (map #(paid (:baseline %) owner)
                                                     order-comparisons))]
                   {:owner owner
                    :baseline-payment baseline-payment
                    :worst-payment worst-payment
                    :baseline-loss (- baseline-payment worst-payment)}))
               (:claims case-input))))

;; The claim order that pays that participant the least.
(def adversarial-comparison
  (apply min-key #(paid (:baseline %) (:owner adversarial-target))
         order-comparisons))

;; Each participant's pro-rata payment.
(def protected-payment-map
  (into {} (map (fn [owner] [owner (paid protected owner)])
                (map :owner (:claims case-input)))))

;; True when pro-rata payments are the same for every claim order.
(def protected-order-independent?
  (every? #(= protected-payment-map
              (into {} (map (fn [owner] [owner (paid (:protected %) owner)])
                            (map :owner (:claims case-input)))))
          order-comparisons))

;; True when at least one participant's first-come-first-served payment changes with the claim order.
(def order-sensitive-owner?
  (some (fn [owner]
          (> (count (distinct (map #(paid (:baseline %) owner) order-comparisons))) 1))
        (map :owner (:claims case-input))))

;; Every ordering of the participants, generated here independently of the model.
(def expected-orders
  (letfn [(permutations [xs]
            (if (empty? xs)
              [[]]
              (for [x xs, suffix (permutations (remove #{x} xs))]
                (into [x] suffix))))]
    (set (permutations (mapv :owner (:claims case-input))))))
;; The orders the model actually evaluated, in the order it returned them.
(def observed-orders (mapv :order order-comparisons))

;; The checks this notebook must pass: all six orders evaluated, cash conserved, restricted cash unchanged, and the adversarial case is a real worst case.
(def simulation-checks
  {:all-claim-orders-evaluated
   ;; Counting results is not enough: a duplicated ordering could hide a
   ;; missing one. Require no duplicates and exact agreement with the full set
   ;; of permutations.
   (and (= (count observed-orders) (count (set observed-orders)))
        (= (set observed-orders) expected-orders))
   :baseline-and-alternative-payments-conserve-available
   (every? (fn [{:keys [baseline protected accounting]}]
             (and (= (:available case-input) (:liability baseline))
                  (= (:available case-input) (:liability protected))
                  (get-in accounting [:baseline :valid?])
                  (get-in accounting [:protected :valid?])))
           order-comparisons)
   :restricted-cash-unchanged
   (every? #(and (= (:restricted case-input) (:restricted-cash (:baseline %)))
                 (= (:restricted case-input) (:restricted-cash (:protected %))))
           order-comparisons)
   :pro-rata-payment-order-independent protected-order-independent?
   :fcfs-payment-order-sensitive order-sensitive-owner?
   :baseline-order-present (some? baseline-comparison)
   :rendered-accounting-branches-valid
   (every? #(and (get-in % [:accounting :baseline :valid?])
                 (get-in % [:accounting :alternative :valid?]))
           comparison-projections)
   :adversarial-order-is-distinct-worst-case
   (and (pos? (:baseline-loss adversarial-target))
        (not= baseline-order (:order adversarial-comparison))
        (= (:worst-payment adversarial-target)
           (paid (:baseline adversarial-comparison)
                 (:owner adversarial-target))))})

(when-not (every? true? (vals simulation-checks))
  (throw (ex-info "Withdrawal-order simulation checks failed"
                  {:checks simulation-checks
                   :case case-input})))

;; For one participant, the claim order that pays them least, alongside their pro-rata payment.
(defn- worst-order-for [owner]
  (let [comparison (apply min-key #(paid (:baseline %) owner) order-comparisons)]
    {:owner owner
     :order (:order comparison)
     :baseline-payment (paid (:baseline comparison) owner)
     :alternative-payment (paid (:protected comparison) owner)
     :delta (get (:exact-owner-payment-delta comparison) owner)}))

;; The worst-order result for every participant.
(def counterexamples
  (mapv worst-order-for (map :owner (:claims case-input))))

;; The data the comparison view renders: parameters, orders, payments, checks and stated limitations.
(def comparison-projection
  {:scenario-id :withdrawal-order-under-insufficient-liquidity
   :title "When liquidity is short, does claim order decide who gets paid?"
   :summary "The same 100-unit request set is evaluated under first-come-first-served and protected pro-rata allocation. The declared order is the baseline; a reproducible worst-case permutation for the most exposed participant is shown as an adversarial ordering variation, alongside all six permutations."
   :parameters [["Gross synthetic assets" (:gross case-input)]
                ["Available cash" (:available case-input)]
                ["Restricted cash" (:restricted case-input)]
                ["Requests" (str/join ", " (map (fn [{:keys [owner requested]}]
                                                   (str (name owner) " " requested))
                                                 (:claims case-input)))]
                ["Baseline claim order" (str/join " → " (map name baseline-order))]
                ["Adversarial selection" (str (name (:owner adversarial-target))
                                               " has the largest baseline-to-worst FCFS loss; ties follow declared participant order")]]
   :participants (mapv :owner (:claims case-input))
   :baseline-policy "First-come-first-served"
   :alternative-policy "Protected pro-rata"
   :baseline-order baseline-order
   :adversarial-variation
   {:target (:owner adversarial-target)
    :order (:order adversarial-comparison)
    :baseline-payment (:baseline-payment adversarial-target)
    :adversarial-payment (:worst-payment adversarial-target)
    :pro-rata-payment (paid (:protected adversarial-comparison)
                            (:owner adversarial-target))}
   :comparisons comparison-projections
   :checks simulation-checks
   :counterexamples counterexamples
   :reproduction "From the prf-notebooks repository root:\n  bin/prf-notebooks run withdrawal-policy-comparison --with-prf-host\n\nThe framework revision and runtime aliases are pinned in data/notebook-runtime.edn."
   :limitations ["The Economic and Assurance Simulation uses synthetic integer units and does not move funds or model deployed settlement behavior."
                 "The adversarial variation is a counterfactual claim-order input to the FCFS function; it does not simulate a strategic agent, mempool, transaction race or concurrent execution."
                 "The protected pro-rata policy is a model alternative, not a claim that the current local reserve enforces it."]})

(clerk/html
 [:section
  [:h2 "Declared baseline and worst-case ordering variation"]
  [:p (str "The baseline uses the reference case's declared claim order. The adversarial counterfactual chooses the permutation that minimizes FCFS payment for "
           (name (:owner adversarial-target))
           ", selected as the participant with the largest loss from baseline to worst order. Ties follow the fixture's participant order.")]
  (clerk/table
   {:head [:case :claim_order :target :fcfs_payment :pro_rata_payment]
    :rows [["Baseline" (str/join " → " (map name baseline-order))
            (name (:owner adversarial-target)) (:baseline-payment adversarial-target)
            (paid protected (:owner adversarial-target))]
           ["Adversarial ordering variation"
            (str/join " → " (map name (:order adversarial-comparison)))
            (name (:owner adversarial-target)) (:adversarial-payment adversarial-target)
            (paid (:protected adversarial-comparison) (:owner adversarial-target))]]
    :row-keys [:case :claim_order :target :fcfs_payment :pro_rata_payment]})
  [:p "Only claim order changes. The underlying claims and available liquidity remain fixed; the comparison is a deterministic model output, not observed transaction ordering."]])

(clerk/html (simulation/render-comparison comparison-projection))
