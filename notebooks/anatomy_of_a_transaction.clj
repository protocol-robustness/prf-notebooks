^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true}
(ns notebooks.anatomy-of-a-transaction
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [resolver-sim.pro-rata.canonical-effects :as effects]
            [resolver-sim.pro-rata.transact :as transact]))

;; # Anatomy of a transaction
;;
;; **In plain words:** Takes one set of operations and shows that their order
;; matters: two valid orders reach the same balances, and an invalid order is
;; rejected. All balances are synthetic; no real token is involved.
;;
;;
;; A transaction is an ordered set of operations, not just its final balance
;; changes. This notebook uses PRF's canonical effect and bounded transaction
;; witness implementations to compare two valid histories and one invalid order.
;; All balances are synthetic units; no token or deployed contract is involved.

(def transaction-fixture
  (-> "data/reference-fixtures/transaction-effects-v1.edn"
      io/resource
      slurp
      edn/read-string))

(def alice (get-in transaction-fixture [:participants :alice :quantity-root]))
(def bob (get-in transaction-fixture [:participants :bob :quantity-root]))
(def carol (get-in transaction-fixture [:participants :carol :quantity-root]))
(def operation-semantics-root (str "sha256:" (apply str (repeat 63 "0")) "4"))
(def trace-policy-root (str "sha256:" (apply str (repeat 63 "0")) "5"))
(def opening-state
  (into {} (map (fn [[_ {:keys [quantity-root opening]}]] [quantity-root opening])
                (:participants transaction-fixture))))

(defn- fixture-history-operations [history-id]
  (let [history (some #(when (= history-id (:history/id %)) %)
                      (:histories transaction-fixture))]
    (mapv (fn [{:keys [participant delta]}]
            {:quantity-root (get-in transaction-fixture
                                    [:participants participant :quantity-root])
             :delta delta})
          (:operations history))))

(def transaction-a-operations (fixture-history-operations :transaction-a))
(def transaction-b-operations (fixture-history-operations :transaction-b))

(def reversed-operations (fixture-history-operations :transaction-a-reversed))

(def canonical-transition
  (effects/transition opening-state
                      [(effects/delta alice -40)
                       (effects/delta bob 10)
                       (effects/delta carol 30)]))

(def trace-policy {:max-fixed-steps 2 :max-steps-per-effect 2})

(defn- transact-and-bind [operations]
  (let [transaction (transact/build-transaction
                     {:operations operations
                      :operation-semantics-root operation-semantics-root
                      :trace-policy-root trace-policy-root})
        trace (transact/execute opening-state transaction canonical-transition trace-policy)
        binding (transact/bind-transition
                 canonical-transition transaction trace
                 (:binding-semantics/root (transact/build-binding-semantics :effect-exact)))]
    {:transaction transaction :trace trace :binding binding}))

(def valid-a (transact-and-bind transaction-a-operations))
(def valid-b (transact-and-bind transaction-b-operations))
(def final-state
  (effects/apply-effects opening-state (:effects canonical-transition)))

(def expected-state
  (into {}
        (map (fn [[participant balance]]
               [(get-in transaction-fixture [:participants participant :quantity-root])
                balance])
             (get-in transaction-fixture [:expected :final-balances]))))

(def fixture-conformance
  {:expected-final-balances-match?
   (= expected-state final-state)
   :valid-histories-share-expected-endpoint?
   (and (= (:transition/output-root (:trace valid-a))
           (effects/state-root expected-state))
        (= (:transition/output-root (:trace valid-b))
           (effects/state-root expected-state)))
   :valid-histories-have-distinct-ordered-identities?
   (not= (:transact/root (:transaction valid-a))
         (:transact/root (:transaction valid-b)))
   :valid-histories-bind-the-same-canonical-transition?
   (and (= (:canonical-effect-transition/root canonical-transition)
           (get-in valid-a [:binding :canonical-transition/root]))
        (= (:canonical-effect-transition/root canonical-transition)
           (get-in valid-b [:binding :canonical-transition/root])))
   :reversed-history-rejected?
   (:rejected? (try
                 (let [transaction (transact/build-transaction
                                    {:operations reversed-operations
                                     :operation-semantics-root operation-semantics-root
                                     :trace-policy-root trace-policy-root})]
                   (transact/execute opening-state transaction canonical-transition trace-policy)
                   {:rejected? false})
                 (catch clojure.lang.ExceptionInfo _
                   {:rejected? true})))})

(when-not (every? true? (vals fixture-conformance))
  (throw (ex-info "transaction fixture does not match pinned transaction execution"
                  {:fixture/id (:fixture/id transaction-fixture)
                   :conformance fixture-conformance})))

(defn- operation-state-rows [history operations rejected?]
  (loop [remaining operations
         state opening-state
         index 0
         rows [[history 0 "Opening state" (state alice) (state bob) (state carol) "start"]]]
    (if-let [{:keys [quantity-root delta]} (first remaining)]
      (let [next-state (if rejected?
                         (update state quantity-root + delta)
                         (effects/apply-effects state
                                                [(effects/delta quantity-root delta)]))
            underflow? (some neg? (vals next-state))
            status (if (and rejected? underflow?)
                     "rejected: intermediate balance < 0"
                     "applied")
            next-rows (conj rows [history (inc index)
                                  (str (cond (= quantity-root alice) "Alice"
                                             (= quantity-root bob) "Bob"
                                             :else "Carol")
                                       " " (if (pos? delta) "+" "") delta)
                                  (next-state alice) (next-state bob) (next-state carol)
                                  status])]
        (if (and rejected? underflow?)
          next-rows
          (recur (next remaining) next-state (inc index) next-rows)))
      rows)))

(def transaction-state-rows
  (vec (concat (operation-state-rows "A · valid" transaction-a-operations false)
               (operation-state-rows "B · valid" transaction-b-operations false)
               (operation-state-rows "A · reversed" reversed-operations true))))

(def invalid-order
  (try
    (let [transaction (transact/build-transaction
                       {:operations reversed-operations
                        :operation-semantics-root operation-semantics-root
                        :trace-policy-root trace-policy-root})]
      (transact/execute opening-state transaction canonical-transition trace-policy)
      {:rejected? false})
    (catch clojure.lang.ExceptionInfo error
      {:rejected? true :reason (.getMessage error)})))

(def balances-table
  {:head [:participant :opening :transaction-a :transaction-b :same-outcome]
   :rows [[:alice (opening-state alice) (final-state alice) (final-state alice) "yes"]
          [:bob (opening-state bob) (final-state bob) (final-state bob) "yes"]
          [:carol (opening-state carol) (final-state carol) (final-state carol) "yes"]]
   :row-keys [:participant :opening :transaction-a :transaction-b :same-outcome]})

(clerk/table balances-table)

(clerk/table
 {:head [:history :step :operation :alice :bob :carol :result]
  :rows transaction-state-rows
  :row-keys [:history :step :operation :alice :bob :carol :result]})

(clerk/html
 [:p {:style {:color "#166534"}}
  (str "Shared fixture matches the pinned transaction execution: "
       (count (filter true? (vals fixture-conformance))) "/"
       (count fixture-conformance) " checks passed. This is a local learning-fixture check.")])

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/table
 {:head [:history :operations :trace-steps :transaction-root :binding]
  :rows [["A · Alice → Bob → Carol"
          (str/join ", " (map (fn [{:keys [quantity-root delta]}]
                                (str (cond (= quantity-root alice) "Alice"
                                           (= quantity-root bob) "Bob"
                                           :else "Carol") " " delta))
                              transaction-a-operations))
          (get-in valid-a [:trace :trace/length])
          (get-in valid-a [:transaction :transact/root])
          (get-in valid-a [:binding :binding/mode])]
         ["B · Alice pays both"
          (str/join ", " (map (fn [{:keys [quantity-root delta]}]
                                (str (cond (= quantity-root alice) "Alice"
                                           (= quantity-root bob) "Bob"
                                           :else "Carol") " " delta))
                              transaction-b-operations))
          (get-in valid-b [:trace :trace/length])
          (get-in valid-b [:transaction :transact/root])
          (get-in valid-b [:binding :binding/mode])]]
  :row-keys [:history :operations :trace-steps :transaction-root :binding]})

(clerk/html
 [:section
  [:h2 "Same balances, different histories"]
  [:p "Both ordered histories produce Alice 60, Bob 10, and Carol 30. PRF's effect-exact binding confirms that each trace realizes the same canonical net transition while retaining a distinct ordered transaction identity."]
  [:h2 "A valid final sum can still hide an invalid order"]
  [:p (if (:rejected? invalid-order)
        (str "Reversing the first two operations is rejected during execution: " (:reason invalid-order) ". The last table shows the rejected intermediate state as a counterfactual; it is not committed because the transaction fails.")
        "Unexpected result: the reversed transaction order was accepted.")]
  [:p {:style {:color "#64748b"}}
   "This demonstrates local model execution and intermediate underflow checks. It does not establish external authority, admission, token transfer, or deployed settlement."]])
